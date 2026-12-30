# launchdarkly

LaunchDarkly's agent skills and hosted MCP server, packaged as a Tessl plugin.

## Source

Converted from the `launchdarkly` Claude Code plugin in [launchdarkly/ai-tooling](https://github.com/launchdarkly/ai-tooling) at commit `e369180` (plugin version 1.1.0). The skill set matches that plugin's `.claude-plugin/plugin.json`: 26 skills across feature flags, release autopilot, metrics, and AgentControl. The content is licensed Apache-2.0; see `LICENSE`.

Skills keep their upstream `skills/<category>/<skill>/` layout so the relative links between categories keep working. The manifest lists each skill explicitly.

## Differences from the Claude Code plugin

- The manifest drops `keywords`, which Tessl plugins don't have.
- The MCP server (`https://mcp.launchdarkly.com/mcp`) is declared in `.mcp.json` and referenced from the manifest. The upstream empty `headers` object is omitted. Authentication happens through the server's OAuth flow.
- Upstream promptfoo evals are not carried over; they don't run under `tessl eval`.
- Some skills link to upstream skills that the Claude plugin never shipped (`onboarding/sdk-install`, `launchdarkly-guarded-rollout`). Those links were already dangling in the Claude plugin and still are.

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

## Updating from upstream

Copy the skill directories listed in upstream `.claude-plugin/plugin.json` over `skills/`, update the `skills` list in `.tessl-plugin/plugin.json` if it changed, and record the new commit above.
