---
name: launchdarkly-keycard-bridge
description: Explains and troubleshoots the LaunchDarkly-Run MCP server, which reaches LaunchDarkly's MCP tools from a Tessl run with a LaunchDarkly token that Keycard hands the run itself, with no user sign-in. Use when LaunchDarkly MCP tools are missing or failing in a Tessl run (cloud launch, factory or Loop), when the LaunchDarkly server asks for an OAuth sign-in that a headless run can't do, or when setting up an environment so runs can use LaunchDarkly.
---

# LaunchDarkly MCP in a Tessl run

Two MCP servers can offer the same LaunchDarkly tools:

- **LaunchDarkly**, which the plugin declares: LaunchDarkly's MCP server through Keycard's gateway, over HTTP. A person signs in with Keycard through the browser the first time. A headless run can't, so in a run it shows as needing authentication and offers no tools.
- **LaunchDarkly-Run**, which a repository declares itself: a local server, this skill's `scripts/mcp_bridge.py`, for Tessl runs. It exchanges the run's Tessl identity with Keycard for a LaunchDarkly API token held in Keycard's vault, and relays the agent's MCP messages to LaunchDarkly's MCP server with it. No person signs in, and the token is never written anywhere.

In a run, use the tools from **LaunchDarkly-Run**. On a laptop it starts with no tools, and **LaunchDarkly** is the one to use.

## Declaring LaunchDarkly-Run in a repository

The plugin doesn't declare LaunchDarkly-Run, so a repository whose runs need LaunchDarkly adds it to its own agent configs. Point the path at the repository's copy of `scripts/mcp_bridge.py`: where `tessl install` put this skill, or the repository's vendored copy. Paths are relative to the repository root, where the agent starts the server. `<path>` below stands for that path, for example `.agents/skills/launchdarkly-keycard-bridge/scripts/mcp_bridge.py`.

Claude Code, in `.mcp.json` under `mcpServers` (it passes the run's environment through):

```json
"LaunchDarkly-Run": {
  "type": "stdio",
  "command": "python3",
  "args": ["<path>"]
}
```

Codex, in `.codex/config.toml`. Codex passes a local server only the variables named in `env_vars`, so the list is required; an entry without `command` stops Codex loading its config at all:

```toml
[mcp_servers.LaunchDarkly-Run]
command = "python3"
args = ["<path>"]
env_vars = ["TESSL_ID_TOKEN", "KEYCARD_CLIENT_ID", "TESSL_IDC_KEYCARD_ISSUER", "LAUNCHDARKLY_MCP_KEYCARD_RESOURCE"]
```

Check with `codex mcp list` that the config loads and lists LaunchDarkly-Run.

## What a run needs

The run's environment must set:

- `TESSL_IDC_KEYCARD_ISSUER`: the Keycard zone.
- `KEYCARD_CLIENT_ID`: the Keycard application that trusts this environment's Tessl identity.
- `LAUNCHDARKLY_MCP_KEYCARD_RESOURCE`: the Keycard resource whose credential is the LaunchDarkly token, such as `https://mcp.launchdarkly.com/mcp/launchdarkly` when that resource holds a LaunchDarkly API token in the zone's vault.

Tessl provides the run's `TESSL_ID_TOKEN` when the first two are set. In Keycard, the application must be allowed that resource (a dependency or a policy), and the resource's vault must hold the token.

What the tools may do is up to the token's LaunchDarkly role: Keycard hands over the token and doesn't see the calls.

## When the tools are missing or fail

Read the server's stderr or the error it returns; the bridge never prints a token.

- **"not set: …"**: the environment is missing one of the settings above. Name it in the report; don't look for credentials elsewhere.
- **"Keycard refused the exchange: HTTP 4xx: …"**: Keycard doesn't trust this run's identity for this application, the application isn't allowed the resource, or the resource has no token in its vault. Report Keycard's error text.
- **"LaunchDarkly answered HTTP 401"**: the token in the vault is wrong, expired or revoked.
- **"LaunchDarkly answered HTTP 403"** or a tool error about permissions: the token's role doesn't allow that action.
- **No LaunchDarkly-Run server at all**: the repository hasn't declared it, or its path doesn't point at the script. See "Declaring LaunchDarkly-Run in a repository".
- **LaunchDarkly-Run has no tools under Codex**: without `env_vars` the bridge sees no Keycard settings and serves no tools. Check the entry in `.codex/config.toml`.

Never fall back to a person's login, a token from somewhere else, or another way in. Report what failed and stop.

## Settings

- `LAUNCHDARKLY_MCP_URL`: another LaunchDarkly MCP endpoint. The default is `https://mcp.launchdarkly.com/mcp`.
- `LAUNCHDARKLY_MCP_BRIDGE_DEBUG=1`: log each message's method to stderr.
