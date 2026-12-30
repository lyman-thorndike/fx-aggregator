#!/usr/bin/env python3
"""Minimal Jira Cloud REST API client for the jira-tickets skills.

Standard library only. Reads JIRA_EMAIL and JIRA_API_TOKEN from the
environment and never prints the token. Every command prints one JSON object
on stdout; errors go to stderr with a non-zero exit code.

Commands:
  search-label  --site S --project KEY --label L
  create        --site S --project KEY --issue-type T --summary S
                --description-file F [--label L]... [--dedupe-label L]
  assign        --site S --issue KEY --account-id ID
  add-label     --site S --issue KEY --label L
  link          --site S --issue KEY --url U --title T
  issue         --site S --issue KEY
  add-watcher   --site S --issue KEY --account-id ID
  myself        --site S
  permissions   --site S --project KEY [--permission P]...
  user-search   --site S --query EMAIL
  assignable    --site S --project KEY --account-id ID

Requests go only over HTTPS: a --site with any other scheme fails before
the credentials are read. Requests never follow redirects: a 3xx answer is an error, so the
credentials are only ever sent to the site --site names.

`create --dedupe-label L` searches for an issue carrying label L first and,
when one exists, prints it with "created": false instead of filing a second.
`create` files the issue unassigned, whatever the project's default assignee.
When Jira may have filed it without saying so (no response, HTTP 5xx, or a
response cut short or without an issue key), it exits with EXIT_UNCERTAIN:
Jira's search can miss an issue that new, so a retry could file a second one.

The description file is plain text converted to Atlassian Document Format:
`## ` lines become headings, `- ` lines become bullet items, blank lines
separate paragraphs, `backticked` spans become inline code, `[text](https://...)`
becomes a link and `[~accountid:ID]` mentions that Jira user.

`permissions` checks the project permissions the jira-tickets skills write
with, unless --permission names others. `user-search --query EMAIL` prints a
`match` only for the one active Atlassian user whose visible email is EMAIL:
a user whose email Jira hides never matches.
"""

import argparse
import base64
import http.client
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

EXIT_HTTP = 1
EXIT_CONFIG = 2
EXIT_UNCERTAIN = 3


class NoRedirects(urllib.request.HTTPRedirectHandler):
    """Refuse every redirect, so the Authorization header goes only to the site
    named by --site. urllib would otherwise copy it to whatever host a 3xx names."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


OPENER = urllib.request.build_opener(NoRedirects)


class JiraError(Exception):
    def __init__(self, message, code=EXIT_HTTP, status=None):
        super().__init__(message)
        self.code = code
        self.status = status


# Tests point the client at a plain-HTTP stub server on localhost and set
# this; nothing else should. Every real request goes over HTTPS.
ALLOW_PLAIN_HTTP = False


def base_url(site):
    site = site.strip().rstrip("/")
    if not site:
        raise JiraError("--site is empty", EXIT_CONFIG)
    scheme = re.match(r"^([A-Za-z][A-Za-z0-9+.-]*)://", site)
    if not scheme:
        return "https://" + site
    if scheme.group(1).lower() == "https" or (scheme.group(1).lower() == "http" and ALLOW_PLAIN_HTTP):
        return site
    raise JiraError(f"--site must use https, not {scheme.group(1)}: the Jira credentials are never "
                    "sent without encryption", EXIT_CONFIG)


def auth_header():
    email = os.environ.get("JIRA_EMAIL", "")
    token = os.environ.get("JIRA_API_TOKEN", "")
    missing = [name for name, value in (("JIRA_EMAIL", email), ("JIRA_API_TOKEN", token)) if not value]
    if missing:
        raise JiraError("missing environment variable(s): " + ", ".join(missing), EXIT_CONFIG)
    raw = f"{email}:{token}".encode()
    return "Basic " + base64.b64encode(raw).decode()


def request(site, method, path, body=None):
    url = base_url(site) + path
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", auth_header())
    req.add_header("Accept", "application/json")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    try:
        with OPENER.open(req, timeout=30) as resp:
            text = resp.read().decode()
        return json.loads(text) if text.strip() else {}
    except urllib.error.HTTPError as err:
        if 300 <= err.code < 400:
            raise JiraError(f"{method} {path} failed: HTTP {err.code}: Jira answered with a redirect, "
                            "which is never followed so the credentials stay with --site; "
                            "check that --site names the Jira Cloud site itself",
                            status=err.code) from None
        raise JiraError(f"{method} {path} failed: HTTP {err.code}: {error_detail(err)}",
                        status=err.code) from None
    except urllib.error.URLError as err:
        raise JiraError(f"{method} {path} failed: {err.reason}") from None
    except (OSError, ValueError, http.client.HTTPException) as err:
        raise JiraError(f"{method} {path} failed: {err}") from None


def error_detail(err):
    try:
        payload = json.loads(err.read().decode())
        messages = [str(m) for m in payload.get("errorMessages") or []]
        messages += [f"{k}: {v}" for k, v in (payload.get("errors") or {}).items()]
    except (ValueError, OSError, AttributeError, TypeError, http.client.HTTPException):
        return err.reason
    return "; ".join(messages) or err.reason


def browse_url(site, key):
    return f"{base_url(site)}/browse/{key}"


INLINE = re.compile(r"`(?P<code>[^`]+)`"
                    r"|\[~accountid:(?P<mention>[^\]\s]+)\]"
                    r"|\[(?P<label>[^\]]+)\]\((?P<href>https?://[^\s)]+)\)")


def inline_nodes(text):
    nodes = []
    pos = 0
    for m in INLINE.finditer(text):
        if m.start() > pos:
            nodes.append({"type": "text", "text": text[pos:m.start()]})
        if m["code"]:
            nodes.append({"type": "text", "text": m["code"], "marks": [{"type": "code"}]})
        elif m["mention"]:
            nodes.append({"type": "mention", "attrs": {"id": m["mention"]}})
        else:
            nodes.append({"type": "text", "text": m["label"],
                          "marks": [{"type": "link", "attrs": {"href": m["href"]}}]})
        pos = m.end()
    if pos < len(text):
        nodes.append({"type": "text", "text": text[pos:]})
    return nodes


def adf_links(node):
    """Every link target in an ADF document: link marks and bare URLs in text."""
    links = []
    if isinstance(node, dict):
        for mark in node.get("marks") or []:
            href = (mark.get("attrs") or {}).get("href") if mark.get("type") == "link" else None
            if href:
                links.append(href)
        if node.get("type") == "text":
            links += re.findall(r"https?://[^\s)\]>]+", node.get("text") or "")
        for child in node.get("content") or []:
            links += adf_links(child)
    return list(dict.fromkeys(links))


def to_adf(text):
    content = []
    paragraph = []
    bullets = []

    def flush():
        if paragraph:
            content.append({"type": "paragraph", "content": inline_nodes(" ".join(paragraph))})
            paragraph.clear()
        if bullets:
            content.append({
                "type": "bulletList",
                "content": [
                    {"type": "listItem", "content": [{"type": "paragraph", "content": inline_nodes(item)}]}
                    for item in bullets
                ],
            })
            bullets.clear()

    for line in text.splitlines():
        stripped = line.strip()
        if not stripped:
            flush()
        elif stripped.startswith("## "):
            flush()
            content.append({"type": "heading", "attrs": {"level": 2}, "content": inline_nodes(stripped[3:])})
        elif stripped.startswith("- "):
            if paragraph:
                flush()
            bullets.append(stripped[2:])
        else:
            if bullets:
                flush()
            paragraph.append(stripped)
    flush()
    return {"type": "doc", "version": 1, "content": content}


def check_project(project):
    if not re.fullmatch(r"[A-Z][A-Z0-9_]*", project):
        raise JiraError(f"--project must be a Jira project key such as SEC, got {project!r}", EXIT_CONFIG)


def search_label(site, project, label):
    check_project(project)
    if not re.fullmatch(r"[^\s\"\\]+", label):
        raise JiraError(f"--label must have no spaces, quotes or backslashes, got {label!r}", EXIT_CONFIG)
    jql = f'project = "{project}" AND labels = "{label}" ORDER BY created ASC'
    result = request(site, "POST", "/rest/api/3/search/jql", {
        "jql": jql,
        "fields": ["summary", "status", "assignee"],
        "maxResults": 50,
    })
    issues = []
    for issue in result.get("issues", []):
        fields = issue.get("fields") or {}
        issues.append({
            "key": issue["key"],
            "url": browse_url(site, issue["key"]),
            "summary": fields.get("summary"),
            "status": (fields.get("status") or {}).get("name"),
        })
    return {"issues": issues}


def create(site, project, issue_type, summary, description, labels, dedupe_label=None):
    if dedupe_label:
        existing = search_label(site, project, dedupe_label)["issues"]
        if existing:
            return {"created": False, **existing[0]}
        if dedupe_label not in labels:
            labels = [*labels, dedupe_label]
    fields = {
        "project": {"key": project},
        "issuetype": {"name": issue_type},
        "summary": summary,
        "description": to_adf(description),
        "assignee": None,
    }
    if labels:
        fields["labels"] = labels
    try:
        result = request(site, "POST", "/rest/api/3/issue", {"fields": fields})
    except JiraError as err:
        if err.status is not None and err.status < 500:
            raise
        raise uncertain(err) from None
    key = result.get("key") if isinstance(result, dict) else None
    if not isinstance(key, str) or not key:
        raise uncertain("POST /rest/api/3/issue returned no issue key")
    return {"created": True, "key": key, "url": browse_url(site, key)}


def uncertain(reason):
    return JiraError(f"{reason}; Jira may have created the issue, so do not retry: "
                     "check the project for it first", EXIT_UNCERTAIN)


def assign(site, key, account_id):
    request(site, "PUT", f"/rest/api/3/issue/{urllib.parse.quote(key)}/assignee", {"accountId": account_id})
    return {"key": key, "assignee": account_id}


def add_label(site, key, label):
    request(site, "PUT", f"/rest/api/3/issue/{urllib.parse.quote(key)}", {"update": {"labels": [{"add": label}]}})
    return {"key": key, "label": label}


def link(site, key, url, title):
    result = request(site, "POST", f"/rest/api/3/issue/{urllib.parse.quote(key)}/remotelink", {
        "globalId": url,
        "object": {"url": url, "title": title},
    })
    return {"key": key, "url": url, "linkId": result.get("id")}


def issue(site, key):
    fields = "summary,status,resolution,assignee,labels,project,description"
    result = request(site, "GET", f"/rest/api/3/issue/{urllib.parse.quote(key)}?fields={fields}")
    f = result.get("fields") or {}
    status = f.get("status") or {}
    return {
        "key": result.get("key", key),
        "url": browse_url(site, result.get("key", key)),
        "project": (f.get("project") or {}).get("key"),
        "summary": f.get("summary"),
        "status": status.get("name"),
        "statusCategory": (status.get("statusCategory") or {}).get("key"),
        "resolution": (f.get("resolution") or {}).get("name"),
        "assignee": (f.get("assignee") or {}).get("accountId"),
        "labels": f.get("labels") or [],
        "descriptionLinks": adf_links(f.get("description")),
    }


def add_watcher(site, key, account_id):
    request(site, "POST", f"/rest/api/3/issue/{urllib.parse.quote(key)}/watchers", account_id)
    return {"key": key, "watcher": account_id}


def user_fields(user):
    return {k: user.get(k) for k in ("accountId", "displayName", "emailAddress", "active", "accountType")}


def myself(site):
    return user_fields(request(site, "GET", "/rest/api/3/myself"))


WRITE_PERMISSIONS = ["CREATE_ISSUES", "EDIT_ISSUES", "ASSIGN_ISSUES", "ADD_COMMENTS", "LINK_ISSUES"]


def permissions(site, project, keys):
    check_project(project)
    keys = keys or WRITE_PERMISSIONS
    query = urllib.parse.urlencode({"projectKey": project, "permissions": ",".join(keys)})
    granted = request(site, "GET", f"/rest/api/3/mypermissions?{query}").get("permissions") or {}
    have = {k: (granted.get(k) or {}).get("havePermission") is True for k in keys}
    return {"project": project, "permissions": have, "all": all(have.values())}


def user_search(site, query):
    users = request(site, "GET", "/rest/api/3/user/search?" + urllib.parse.urlencode({"query": query}))
    users = [user_fields(u) for u in users if isinstance(u, dict)] if isinstance(users, list) else []
    matches = [u for u in users
               if (u["emailAddress"] or "").lower() == query.strip().lower()
               and u["active"] is True and u["accountType"] == "atlassian"]
    return {"users": users, "match": matches[0] if len(matches) == 1 else None}


def assignable(site, project, account_id):
    check_project(project)
    query = urllib.parse.urlencode({"project": project, "accountId": account_id})
    users = request(site, "GET", f"/rest/api/3/user/assignable/search?{query}")
    found = isinstance(users, list) and any(isinstance(u, dict) and u.get("accountId") == account_id
                                            for u in users)
    return {"project": project, "accountId": account_id, "assignable": found}


def parse_args(argv):
    parser = argparse.ArgumentParser(description="Jira Cloud REST API client for the jira-tickets skills.")
    sub = parser.add_subparsers(dest="command", required=True)

    def command(name):
        p = sub.add_parser(name)
        p.add_argument("--site", required=True, help="Jira site, e.g. acme.atlassian.net")
        return p

    p = command("search-label")
    p.add_argument("--project", required=True)
    p.add_argument("--label", required=True)

    p = command("create")
    p.add_argument("--project", required=True)
    p.add_argument("--issue-type", required=True)
    p.add_argument("--summary", required=True)
    p.add_argument("--description-file", required=True)
    p.add_argument("--label", action="append", default=[])
    p.add_argument("--dedupe-label")

    p = command("assign")
    p.add_argument("--issue", required=True)
    p.add_argument("--account-id", required=True)

    p = command("add-label")
    p.add_argument("--issue", required=True)
    p.add_argument("--label", required=True)

    p = command("link")
    p.add_argument("--issue", required=True)
    p.add_argument("--url", required=True)
    p.add_argument("--title", required=True)

    p = command("issue")
    p.add_argument("--issue", required=True)

    p = command("add-watcher")
    p.add_argument("--issue", required=True)
    p.add_argument("--account-id", required=True)

    command("myself")

    p = command("permissions")
    p.add_argument("--project", required=True)
    p.add_argument("--permission", action="append", default=[])

    p = command("user-search")
    p.add_argument("--query", required=True)

    p = command("assignable")
    p.add_argument("--project", required=True)
    p.add_argument("--account-id", required=True)

    return parser.parse_args(argv)


def run(args):
    if args.command == "search-label":
        return search_label(args.site, args.project, args.label)
    if args.command == "create":
        try:
            with open(args.description_file, encoding="utf-8") as f:
                description = f.read()
        except OSError as err:
            raise JiraError(f"cannot read --description-file: {err.strerror}", EXIT_CONFIG) from None
        return create(args.site, args.project, args.issue_type, args.summary, description,
                      args.label, args.dedupe_label)
    if args.command == "assign":
        return assign(args.site, args.issue, args.account_id)
    if args.command == "add-label":
        return add_label(args.site, args.issue, args.label)
    if args.command == "issue":
        return issue(args.site, args.issue)
    if args.command == "add-watcher":
        return add_watcher(args.site, args.issue, args.account_id)
    if args.command == "myself":
        return myself(args.site)
    if args.command == "permissions":
        return permissions(args.site, args.project, args.permission)
    if args.command == "user-search":
        return user_search(args.site, args.query)
    if args.command == "assignable":
        return assignable(args.site, args.project, args.account_id)
    return link(args.site, args.issue, args.url, args.title)


def main(argv=None):
    args = parse_args(sys.argv[1:] if argv is None else argv)
    try:
        result = run(args)
    except JiraError as err:
        print(f"jira_api: {err}", file=sys.stderr)
        return err.code
    print(json.dumps(result))
    return 0


if __name__ == "__main__":
    sys.exit(main())
