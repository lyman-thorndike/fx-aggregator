# launchdarkly

LaunchDarkly's agent skills and hosted MCP server, packaged as a Tessl plugin.

## Source

Converted from the `launchdarkly` Claude Code plugin in [launchdarkly/ai-tooling](https://github.com/launchdarkly/ai-tooling) at commit `e369180` (plugin version 1.1.0). The skill set matches that plugin's `.claude-plugin/plugin.json`: 26 skills across feature flags, release autopilot, metrics, and AgentControl. The content is licensed Apache-2.0; see `LICENSE`.

Skills keep their upstream `skills/<category>/<skill>/` layout so the relative links between categories keep working. The manifest lists each skill explicitly.

## Differences from the Claude Code plugin

- The manifest drops `keywords`, which Tessl plugins don't have.
- The MCP server is LaunchDarkly's, reached through a Keycard gateway at `https://launchdarkly-mcp-jqp41bege1awcemf8tlvo5o97c.mcp.gateway.context.cloud/mcp/launchdarkly` in place of `https://mcp.launchdarkly.com/mcp`. Clients sign in with Keycard (the gateway's OAuth metadata names the markets zone, `https://jqp41bege1awcemf8tlvo5o97c.keycard.cloud/`), and Keycard supplies LaunchDarkly's credential, so neither a person's LaunchDarkly login nor a static token is needed. It's declared in `.mcp.json` and referenced from the manifest; the upstream empty `headers` object is omitted.
- Tessl runs can't do the gateway's browser sign-in, so the `launchdarkly-keycard-bridge` skill ships a local MCP server script, `scripts/mcp_bridge.py`, for them. It exchanges the run's Tessl identity (`TESSL_ID_TOKEN`) with the Keycard zone in `TESSL_IDC_KEYCARD_ISSUER`, as the application in `KEYCARD_CLIENT_ID`, for the credential of the Keycard resource in `LAUNCHDARKLY_MCP_KEYCARD_RESOURCE`: a LaunchDarkly API access token from Keycard's vault. It sends that token straight to `https://mcp.launchdarkly.com/mcp` as a bearer token. (Keycard's gateway refuses its own credential exchange for an application acting as itself, so runs don't go through it.) No person signs in and nothing secret is stored; what the tools may do is up to the token's LaunchDarkly role. The plugin doesn't declare this server: a repository that wants it in runs declares `LaunchDarkly-Run` in its own `.mcp.json` and `.codex/config.toml`, as the skill describes, so the repository owns the entry, including the `env_vars` Codex needs.
- Upstream promptfoo evals are not carried over; they don't run under `tessl eval`.
- Some skills link to upstream skills that the Claude plugin never shipped (`onboarding/sdk-install`, `launchdarkly-guarded-rollout`). Those links were already dangling in the Claude plugin and still are.

## Rules

`rules/flag-before-pr.md` tells the run that implements a change to decide whether it ships behind a flag before opening the pull request. The run uses `should-flag-change`, then `launchdarkly-flag-create` and the repository's own flag interface, with paired flag-on and flag-off tests. It never starts a release, and it leaves the change unflagged, saying why, when a person has to decide or the repository has nothing to put the change behind. The flag-check Loop still reviews the pull request independently.

`rules/flag-serves-old-behaviour.md` applies to any run that creates a flag or puts a change behind one, including runs answering review comments. A new flag must serve the behaviour from before the change in every environment until a person rolls it out. That's targeting off for new behaviour, but the on side for a flag over behaviour that already exists, or for a kill switch. The run reads the flag back in each environment to confirm it before calling the flag done.

Both rules apply in every repository that installs the plugin, and they live here rather than in a repository's `AGENTS.md` on purpose: a comparison of runs with and without the plugin then measures flagging as part of what the plugin brings.

## Verifiers

Twelve `tessl change verify` checks ship inside the skills they come from, under `skills/<category>/<skill>/verifiers/`. Each one checks a repository that uses LaunchDarkly for something its skill tells an agent to do in code. Skills that work only through the MCP server (targeting, approvals, release plans, autopilot settings, discovery) and the two read-only judgment skills, `should-flag-change` and `should-auto-approve`, have none: they leave nothing in the repository to check.

- `launchdarkly-flag-create`: a newly added flag check falls back to the pre-change path, its control branch calls none of the new code, and the old code stays (diff scope).
- `flag-and-release-change`: a new flag guard comes with a flag-on and a flag-off test (diff scope, only in repositories with tests).
- `launchdarkly-flag-cleanup`: removing a flag check keeps exactly one branch and leaves no conditional on a hardcoded value (diff scope).
- `launchdarkly-flag-drift`: every evaluation of one flag key in a file passes the same fallback default, of the right type.
- `launchdarkly-metric-instrument`: `track()` arguments fit the SDK type (context on the server, none on the client, measurements in `metricValue`), and `track()` isn't called while rendering.
- `launchdarkly-metric-create`: browser code uses a client-side ID, and no public-prefixed variable holds a server SDK key.
- `projects` (AgentControl): repositories using the LaunchDarkly AI SDK read the key from `LD_SDK_KEY`, and code that takes an SDK key from the projects API picks the environment by key.
- `tools` (AgentControl): tool functions take one arguments object and don't track their own calls, and custom handlers fill `{{name}}` placeholders and bound their tool loop.
- `online-evals` (AgentControl): every `run_judge`/`runJudge` score is passed to `track()`.

Installing the plugin doesn't turn them on. Add the groups a repository needs to its `tessl.json`; leave out the AgentControl groups in a repository that doesn't use AI configs:

```json
{
  "verify": {
    "groups": {
      "launchdarkly-flag-create": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/feature-flags/launchdarkly-flag-create/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{ts,tsx,js,jsx,mjs,py,go,java,kt,rb,cs,swift}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ]
      },
      "launchdarkly-flag-and-release-change": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/feature-flags/flag-and-release-change/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{ts,tsx,js,jsx,mjs,py,go,java,kt,rb,cs,swift}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**"
        ]
      },
      "launchdarkly-flag-cleanup": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/feature-flags/launchdarkly-flag-cleanup/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{ts,tsx,js,jsx,mjs,py,go,java,kt,rb,cs,swift}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ]
      },
      "launchdarkly-flag-drift": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/feature-flags/launchdarkly-flag-drift/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{ts,tsx,js,jsx,mjs,py,go,java,kt,rb,cs,swift}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ],
        "content": {
          "regexAny": [
            "[Vv]ariation",
            "useFlags"
          ]
        }
      },
      "launchdarkly-metric-instrument": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/metrics/launchdarkly-metric-instrument/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{ts,tsx,js,jsx,mjs,py,go,java,kt,rb,cs,swift}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ],
        "content": {
          "regexAny": [
            "\\b[Tt]rack(Event|Metric|Data)?\\s*\\("
          ]
        }
      },
      "launchdarkly-metric-create": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/metrics/launchdarkly-metric-create/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{ts,tsx,js,jsx,mjs,py,go,java,kt,rb,cs,swift}",
          "**/.env.example",
          "**/.env.*.example"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ],
        "content": {
          "containsAny": [
            "launchdarkly",
            "LAUNCHDARKLY",
            "LD_"
          ]
        }
      },
      "launchdarkly-ai-projects": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/agentcontrol/projects/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{ts,tsx,js,jsx,mjs,py,go,java,kt,rb,cs,swift}",
          "**/*.sh",
          "**/.env.example",
          "**/.env.sample",
          "**/docker-compose*.{yml,yaml}",
          "**/k8s/**/*.{yml,yaml}",
          ".github/workflows/*.{yml,yaml}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ],
        "content": {
          "regexAny": [
            "(?i)launchdarkly",
            "\\bLD_[A-Z_]*KEY",
            "/api/v2/projects"
          ]
        }
      },
      "launchdarkly-ai-tools": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/agentcontrol/tools/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{py,ts,js,mjs}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ],
        "content": {
          "containsAny": [
            "tool_handlers",
            "toolHandlers",
            "Registry(",
            "create_handler",
            "createHandler"
          ]
        }
      },
      "launchdarkly-ai-online-evals": {
        "path": ".tessl/plugins/lyman-thorndike-platform/launchdarkly/skills/agentcontrol/online-evals/verifiers/*.json",
        "level": "warn",
        "include": [
          "**/*.{py,ts,js,mjs}"
        ],
        "exclude": [
          "**/node_modules/**",
          "**/vendor/**",
          "**/dist/**",
          "**/build/**",
          "**/*.min.js",
          "**/generated/**",
          "**/*.test.*",
          "**/*.spec.*",
          "**/*_test.go",
          "**/test_*.py",
          "**/src/test/**",
          "**/tests/**"
        ],
        "content": {
          "containsAny": [
            "run_judge",
            "runJudge"
          ]
        }
      }
    }
  }
}
```

The groups are `warn` because the verifiers haven't been calibrated against a real repository yet. Check the plan with `tessl change verify --dry-run --all --show-files`, sample with `tessl change verify --all --sample 5`, and raise a group to `error` once its failures are consistently real. Calibrate and run them with Tessl's default judge model: don't pass `--model`, locally or in CI, because tuning only holds for the model it was done with. The diff-scope verifiers only run against a change (`tessl change verify --base origin/main`), not with `--all`. The paths assume the plugin's files are under `.tessl/plugins/`, which is true after `tessl install`.

## Flag check Loop

The plugin ships a `flag-check` Loop (`loops/flag-check.json`). On every factory pull request (head branch `tessl/`, label `tessl`), when it's opened, pushed to or closed, it runs the plugin's `flag-check` skill. That skill asks `should-flag-change`, in a run that didn't write the code and without LaunchDarkly access, whether the change should ship behind a flag. It keeps one Tessl finding (tagged `flag-check`, linked to the PR) and one PR comment in step with the answer:

| What the check finds | Finding | PR comment |
| --- | --- | --- |
| Needs a flag and has none, first time | Created, `in-progress` | Posted, with the marker that wakes the shepherd |
| A person needs to decide | Created, `open` | Posted, without the wake marker |
| Still unflagged on a later push | Observation added | Edited (no second wake) |
| Flagged, or no flag needed, on a later push | Observation added, `resolved` | Marked settled |
| Merged unflagged | Observation added, stays open for a person | Unchanged |
| Closed without merging | Observation added, `ignored` as moot | Marked settled |

Runs on one PR don't overlap, and pushes that arrive during a run fold into one follow-up run that reads the latest head. Filter Tessl's findings by the `flag-check` tag to see every PR the check caught, and which shipped unflagged.

Turn it on in a repository's `tessl.json`, binding an environment that has `python3`, `git` and `gh`, and choosing the agent:

```json
{
  "loops": {
    "flag-check": {
      "use": "lyman-thorndike-platform/launchdarkly#flag-check",
      "environments": {
        "flag-check": "<an environment with python3, git and gh>"
      },
      "actions": {
        "flag-check": {
          "agent": "codex"
        }
      }
    }
  }
}
```

**Waking the shepherd.** On a Jira PR, the factory's shepherd acts only on the comments or reviews whose GitHub events started its run, so a `tessl action trigger` wake can't ask it to add a flag. The flag-check comment is the wake instead. It's posted by the Tessl App, and the factory's usual `pr-comment` trigger skips bot comments, so add this trigger to the Loop that holds the `shepherd` action (in the factory, `ticket-to-pr`):

```json
{
  "pr-flag-check": {
    "on": [
      "github:issue_comment.created"
    ],
    "when": {
      "isPullRequest": "true",
      "event.sender.id": "{{ github.tesslApp.userId }}",
      "event.comment.body": {
        "matches": "<!-- tessl-flag-check:needs-flag -->"
      }
    },
    "action": {
      "use": "shepherd",
      "inputs": {
        "GITHUB_PR_NUMBER": "{{ event.issue.number }}",
        "GITHUB_REPOSITORY": "{{ event.repository.full_name }}"
      }
    }
  }
}
```

The shepherd then reads the comment as feedback, checks it, and adds the flag on the PR's branch without widening the change; its push triggers the next check, which resolves the finding. The flag-check comment never ends with `<!-- tessl-factory -->`, which the shepherd would read as its own, and the shepherd's replies don't carry the wake marker, so they don't trigger it again.

## Updating from upstream

Copy the skill directories listed in upstream `.claude-plugin/plugin.json` over `skills/`, update the `skills` list in `.tessl-plugin/plugin.json` if it changed, and record the new commit above.
