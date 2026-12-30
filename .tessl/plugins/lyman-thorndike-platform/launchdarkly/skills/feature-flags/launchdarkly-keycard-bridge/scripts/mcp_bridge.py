#!/usr/bin/env python3
"""A stdio MCP server that relays to LaunchDarkly's MCP server with a token from Keycard.

An agent starts this as a local (stdio) MCP server. It authenticates as the
Tessl run itself, with no user sign-in: the run's identity token
(TESSL_ID_TOKEN) goes to the Keycard zone at TESSL_IDC_KEYCARD_ISSUER as a
jwt-bearer client assertion for the application KEYCARD_CLIENT_ID, with the
Keycard resource named in LAUNCHDARKLY_MCP_KEYCARD_RESOURCE. Keycard answers
with that resource's credential, a LaunchDarkly API access token from its
vault, which is sent to LaunchDarkly's MCP server as a bearer token. A new
token is fetched before the old one expires, and once more if LaunchDarkly
answers 401.

Each newline-delimited JSON-RPC message from stdin is POSTed to LaunchDarkly
(MCP streamable HTTP). JSON and server-sent-event answers are written back to
stdout, one message per line, as they arrive. Requests run concurrently, so a
long tool call doesn't hold up the rest. Redirects are never followed, so
neither the identity token nor the LaunchDarkly token goes anywhere else.

Outside a Tessl run, when none of the three identity variables is set, it
answers as an MCP server with no tools, so a laptop that has the plugin doesn't
show a failed server; people there use the plugin's LaunchDarkly server and
sign in. With only some of them set it stops with an error naming the missing
ones.

Nothing secret is written anywhere: logs go to stderr, carry no token, and
errors keep only Keycard's error/error_description or the HTTP status. A
refused exchange is reported, never worked around.

    LAUNCHDARKLY_MCP_KEYCARD_RESOURCE  the Keycard resource whose credential is the
                                       LaunchDarkly token (a URN). Required in a run.
    LAUNCHDARKLY_MCP_URL               LaunchDarkly's MCP endpoint (default below)
    LAUNCHDARKLY_MCP_BRIDGE_DEBUG      1 to log each message's method to stderr
"""

from __future__ import annotations

import json
import os
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

# Cloudflare, in front of Keycard, refuses Python's default User-Agent (error 1010).
USER_AGENT = "launchdarkly-keycard-bridge/1.0"
EXCHANGE_TIMEOUT = 30
REQUEST_TIMEOUT = 300
REFRESH_MARGIN = 60  # seconds before expiry to mint a new token
IDENTITY = ("TESSL_IDC_KEYCARD_ISSUER", "KEYCARD_CLIENT_ID", "TESSL_ID_TOKEN")
RESOURCE = "LAUNCHDARKLY_MCP_KEYCARD_RESOURCE"
LAUNCHDARKLY_MCP = "https://mcp.launchdarkly.com/mcp"

_secrets: list[str] = []
_out_lock = threading.Lock()


class BridgeError(Exception):
    pass


def redact(text: str) -> str:
    for secret in _secrets:
        if secret:
            text = text.replace(secret, "[redacted]")
    return text


def log(message: str) -> None:
    print(f"launchdarkly-keycard-bridge: {redact(message)}", file=sys.stderr, flush=True)


def emit(message: dict) -> None:
    line = json.dumps(message, separators=(",", ":"))
    with _out_lock:
        sys.stdout.write(line + "\n")
        sys.stdout.flush()


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None  # a redirect becomes an HTTPError; credentials stay put


_opener = urllib.request.build_opener(_NoRedirect())


def https(url: str, what: str) -> str:
    parsed = urllib.parse.urlparse(url)
    local = parsed.scheme == "http" and parsed.hostname in ("127.0.0.1", "localhost", "::1")
    if not parsed.netloc or not (parsed.scheme == "https" or local):
        raise BridgeError(f"{what} must be an https URL")
    return url.rstrip("/")


class Tokens:
    """Gets the LaunchDarkly token from Keycard with the run's identity, and keeps one fresh."""

    def __init__(self, issuer: str, client_id: str, assertion: str, resource: str, debug: bool = False) -> None:
        self.endpoint = https(issuer, "TESSL_IDC_KEYCARD_ISSUER") + "/oauth/2/token"
        self.client_id = client_id
        self.assertion = assertion
        self.resource = resource
        self.debug = debug
        self.lock = threading.Lock()
        self.token: str | None = None
        self.expires = 0.0

    def get(self, force: bool = False) -> str:
        with self.lock:
            if force or not self.token or time.time() > self.expires - REFRESH_MARGIN:
                self._mint()
            assert self.token
            return self.token

    def _mint(self) -> None:
        form = urllib.parse.urlencode({
            "grant_type": "client_credentials",
            "client_id": self.client_id,
            "client_assertion_type": "urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
            "client_assertion": self.assertion,
            "resource": self.resource,
        }).encode()
        req = urllib.request.Request(self.endpoint, data=form, method="POST")
        req.add_header("Content-Type", "application/x-www-form-urlencoded")
        req.add_header("Accept", "application/json")
        req.add_header("User-Agent", USER_AGENT)
        try:
            with _opener.open(req, timeout=EXCHANGE_TIMEOUT) as resp:
                body = json.loads(resp.read().decode() or "{}")
        except urllib.error.HTTPError as err:
            try:
                detail = json.loads(err.read().decode(errors="replace"))
                reason = f"{detail.get('error', '')}: {detail.get('error_description', '')}".strip(": ")
            except (ValueError, AttributeError):
                reason = "an answer that isn't Keycard's own"
            raise BridgeError(f"Keycard refused the exchange: HTTP {err.code}: {redact(reason)[:300]}") from None
        except urllib.error.URLError as err:
            raise BridgeError(f"Keycard could not be reached: {err.reason}") from None
        except ValueError:
            raise BridgeError("Keycard answered with something other than JSON") from None
        token = body.get("access_token") if isinstance(body, dict) else None
        if not isinstance(token, str) or not token:
            raise BridgeError("Keycard returned no access token")
        _secrets.append(token)
        if self.debug:
            log(f"got a LaunchDarkly token from Keycard for {self.resource}; "
                f"expires in {body.get('expires_in', 'an unstated time')} s")
        self.token = token
        try:
            self.expires = time.time() + float(body.get("expires_in") or 300)
        except (TypeError, ValueError):
            self.expires = time.time() + 300


class Bridge:
    def __init__(self, url: str, tokens: Tokens, debug: bool = False) -> None:
        self.url = https(url, "LAUNCHDARKLY_MCP_URL")
        self.tokens = tokens
        self.debug = debug
        self.session_id: str | None = None
        self.protocol: str | None = None
        self.initialized = threading.Event()
        self.threads: list[threading.Thread] = []

    def _request(self, message: dict, token: str) -> urllib.request.Request:
        req = urllib.request.Request(self.url, data=json.dumps(message).encode(), method="POST")
        req.add_header("Content-Type", "application/json")
        req.add_header("Accept", "application/json, text/event-stream")
        req.add_header("Authorization", f"Bearer {token}")
        req.add_header("User-Agent", USER_AGENT)
        if self.session_id:
            req.add_header("Mcp-Session-Id", self.session_id)
        if self.protocol:
            req.add_header("MCP-Protocol-Version", self.protocol)
        return req

    def send(self, message: dict) -> None:
        """POST one message and relay whatever comes back. Errors answer the request, if it is one."""
        is_request = "method" in message and "id" in message
        try:
            self._send(message)
        except BridgeError as err:
            log(f"{message.get('method', 'response')}: {err}")
            if is_request:
                emit({"jsonrpc": "2.0", "id": message["id"],
                      "error": {"code": -32000, "message": redact(str(err))}})
        finally:
            if message.get("method") == "initialize":
                self.initialized.set()

    def _send(self, message: dict) -> None:
        for attempt in (0, 1):
            token = self.tokens.get(force=attempt == 1)
            try:
                resp = _opener.open(self._request(message, token), timeout=REQUEST_TIMEOUT)
            except urllib.error.HTTPError as err:
                if err.code == 401 and attempt == 0:
                    continue  # mint a new token and try once more
                if err.code == 404 and self.session_id:
                    raise BridgeError("LaunchDarkly no longer knows this session; restart the MCP server") from None
                challenge = err.headers.get("WWW-Authenticate", "") if err.headers else ""
                detail = ""
                if 'error_description="' in challenge:
                    detail = ": " + challenge.split('error_description="', 1)[1].split('"', 1)[0][:200]
                else:
                    try:
                        body = err.read().decode("utf-8", errors="replace")
                    except (OSError, AttributeError):
                        body = ""
                    body = " ".join(body.split())
                    if body:
                        detail = ": " + redact(body)[:300]
                raise BridgeError(f"LaunchDarkly answered HTTP {err.code}{detail}") from None
            except urllib.error.URLError as err:
                raise BridgeError(f"LaunchDarkly could not be reached: {err.reason}") from None
            with resp:
                self._relay(message, resp)
            return

    def _relay(self, message: dict, resp) -> None:
        sid = resp.headers.get("Mcp-Session-Id")
        if sid:
            self.session_id = sid
        if resp.status == 202:
            return
        ctype = (resp.headers.get("Content-Type") or "").split(";")[0].strip()
        if ctype == "text/event-stream":
            data: list[str] = []
            for raw in resp:
                line = raw.decode("utf-8", errors="replace").rstrip("\r\n")
                if line.startswith("data:"):
                    data.append(line[5:].lstrip())
                elif line == "" and data:
                    self._emit_text(message, "\n".join(data))
                    data = []
            if data:
                self._emit_text(message, "\n".join(data))
        else:
            text = resp.read().decode("utf-8", errors="replace")
            if text.strip():
                self._emit_text(message, text)

    def _emit_text(self, request: dict, text: str) -> None:
        try:
            parsed = json.loads(text)
        except ValueError:
            log("LaunchDarkly sent something that isn't JSON; dropped it")
            return
        for item in parsed if isinstance(parsed, list) else [parsed]:
            if request.get("method") == "initialize" and item.get("id") == request.get("id"):
                version = (item.get("result") or {}).get("protocolVersion")
                if isinstance(version, str):
                    self.protocol = version
            emit(item)

    def run(self, stream) -> None:
        for raw in stream:
            line = raw.strip()
            if not line:
                continue
            try:
                message = json.loads(line)
            except ValueError:
                log("ignored a line on stdin that isn't JSON")
                continue
            if not isinstance(message, dict):
                log("ignored a batch; MCP over stdio sends one message per line")
                continue
            if self.debug:
                log(f"-> {message.get('method', 'response')} id={message.get('id')}")
            if message.get("method") == "initialize":
                self.send(message)  # everything else needs its session
                continue
            self.initialized.wait()
            thread = threading.Thread(target=self.send, args=(message,), daemon=True)
            thread.start()
            self.threads.append(thread)
            self.threads = [t for t in self.threads if t.is_alive()]
        for thread in self.threads:
            thread.join(timeout=REQUEST_TIMEOUT)


def serve_without_tools(stream) -> None:
    """Outside a run: a valid MCP server with nothing to offer."""
    for raw in stream:
        try:
            message = json.loads(raw)
        except ValueError:
            continue
        if not isinstance(message, dict) or "id" not in message or "method" not in message:
            continue
        method = message["method"]
        if method == "initialize":
            params = message.get("params") or {}
            result = {"protocolVersion": params.get("protocolVersion", "2025-06-18"),
                      "capabilities": {"tools": {}},
                      "serverInfo": {"name": "launchdarkly-keycard-bridge", "version": "1"},
                      "instructions": "Not in a Tessl run with Keycard set up, so this server has no tools. "
                                      "Use the LaunchDarkly MCP server instead."}
        elif method == "tools/list":
            result = {"tools": []}
        elif method == "ping":
            result = {}
        else:
            emit({"jsonrpc": "2.0", "id": message["id"],
                  "error": {"code": -32601, "message": f"{method} isn't available outside a Tessl run"}})
            continue
        emit({"jsonrpc": "2.0", "id": message["id"], "result": result})


def main() -> int:
    missing = [name for name in IDENTITY if not os.environ.get(name)]
    if len(missing) == len(IDENTITY):
        log("not in a Tessl run with Keycard set up; serving no tools")
        serve_without_tools(sys.stdin)
        return 0
    if missing:
        log("not set: " + ", ".join(missing) + ". This server works only in a Tessl run whose environment "
            "is set up for Keycard; it never falls back to another way of signing in.")
        return 2
    assertion = os.environ["TESSL_ID_TOKEN"]
    _secrets.append(assertion)
    resource = os.environ.get(RESOURCE, "")
    if not resource:
        log(f"not set: {RESOURCE}. Set it in the run's environment to the Keycard resource "
            "whose credential is the LaunchDarkly token.")
        return 2
    url = os.environ.get("LAUNCHDARKLY_MCP_URL") or LAUNCHDARKLY_MCP
    issuer = os.environ["TESSL_IDC_KEYCARD_ISSUER"]
    debug = os.environ.get("LAUNCHDARKLY_MCP_BRIDGE_DEBUG") == "1"
    try:
        tokens = Tokens(issuer, os.environ["KEYCARD_CLIENT_ID"], assertion, resource, debug)
        tokens.get()  # fail at start, visibly, if Keycard refuses
        bridge = Bridge(url, tokens, debug=debug)
    except BridgeError as err:
        log(str(err))
        return 3
    log("ready")
    bridge.run(sys.stdin)
    return 0


if __name__ == "__main__":
    sys.exit(main())
