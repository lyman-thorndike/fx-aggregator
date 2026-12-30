# jira-tickets

Factory skills for Jira-based factories. Private to the `lyman-thorndike-platform` workspace.

| Skill              | Does                                                                                             |
| ------------------ | ------------------------------------------------------------------------------------------------ |
| `file-jira-ticket` | Files one Tessl Finding as a Jira Cloud ticket, assigns it to Tessl when within the auto-fix level, and links it back to the Finding |
| `findings-triage`  | Triages a project's open Findings each week, and files the ones worth doing as Jira tickets assigned to Tessl, each with an owner who watches it |

`file-jira-ticket` does for Jira what `tessl-create-issues` does for Linear: a scanning loop records a Finding, and this skill files it as a ticket the factory's Jira implement loop can pick up.

`findings-triage` is the Jira version of `tessl/learn-from-past-work#findings-triage`, for a Learn from past work loop's **Turn findings into tickets** action.

## file-jira-ticket

### Configuration

One plugin serves every Jira factory. Each loop sets:

| Input                   | Required | Meaning                                                                    |
| ----------------------- | -------- | -------------------------------------------------------------------------- |
| `JIRA_SITE`             | yes      | Jira Cloud site, for example `lyman-thorndike-co.atlassian.net`                |
| `JIRA_PROJECT_KEY`      | yes      | Project tickets are filed in, for example `SEC`                            |
| `JIRA_ISSUE_TYPE`       | no       | Issue type, default `Bug`                                                  |
| `JIRA_TESSL_ACCOUNT_ID` | no       | Account ID of the Tessl app user; without it every ticket is left unassigned |

The run's environment must provide `JIRA_EMAIL` and `JIRA_API_TOKEN` for a Jira user that can create, assign and link issues in that project. The skill never prints the token.

A ticket is assigned to Tessl only when its severity is at or below `security.auto_fix_up_to` in the repository's `.standards.yml`:

```yaml
security:
  auto_fix_up_to: medium # low | medium | high | critical
```

Without that key, every ticket is left for a person.

### Example loop

Add to the factory repository's `tessl.json`. The scanning loop starts each Finding's title with `[security] `, and only those Findings trigger a ticket. `jira-security` is the Tessl environment that holds `JIRA_EMAIL` and `JIRA_API_TOKEN`.

```json
{
  "dependencies": {
    "lyman-thorndike-platform/jira-tickets": { "version": "0.2.0" }
  },
  "loops": {
    "file-security-findings": {
      "actions": {
        "file-jira-ticket": {
          "skill": "lyman-thorndike-platform/jira-tickets#file-jira-ticket",
          "agent": "claude-code",
          "environment": "jira-security",
          "inputs": {
            "JIRA_SITE": "lyman-thorndike-co.atlassian.net",
            "JIRA_PROJECT_KEY": "SEC",
            "JIRA_TESSL_ACCOUNT_ID": "<Tessl app user's account ID>"
          }
        }
      },
      "triggers": {
        "security-finding-created": {
          "on": ["tessl:finding.created"],
          "when": { "event.finding.title": { "matches": "^\\[security\\] " } },
          "action": "file-jira-ticket"
        }
      }
    }
  }
}
```

A cloud run cannot install a skill from this private plugin by its registry name: vendor the plugin and point `skill` at the vendored copy, `./.tessl/plugins/lyman-thorndike-platform/jira-tickets#file-jira-ticket` (and `#findings-triage`).

To file a Finding the trigger missed, run `tessl loop trigger <loop id> --action file-jira-ticket --inputs '{"FINDING_ID":"<id>","TESSL_PROJECT_ID":"<project id>"}'`.

Run `tessl loop validate` after adding it. It checks the shape offline but not the event path, so confirm `event.finding.title` against a real `tessl:finding.created` event before relying on the filter.

## findings-triage

Forked from `findings-triage` in `tessl/learn-from-past-work` **1.3.0**. Its invariants, decision order, report and output schema are upstream's; only what Jira needs changed, so carry later upstream releases over by diffing them against 1.3.0. `references/loops-and-links.md`, `references/repository-scope.md` and `schemas/output.schema.json` are upstream's unchanged. The Jira changes are:

- **Intake.** The factory takes a ticket through a `jira:message.sent` trigger whose `when` sets `event.data.invocationType` to `ISSUE_ASSIGNMENT` and whose action runs `tessl/factory#implement-jira`. The routing write is assigning the ticket to the Tessl app (`JIRA_TESSL_ACCOUNT_ID`): the skill creates the ticket complete and unassigned, adds its owner as a watcher, and assigns it last.
- **Write grant and identity.** Environments have no Jira access setting, so the skill checks the credentials themselves: `myself` for the identity, `mypermissions` on the project for `CREATE_ISSUES`, `EDIT_ISSUES`, `ASSIGN_ISSUES`, `ADD_COMMENTS` and `LINK_ISSUES`, and that the Tessl app is assignable there. If any check fails it files nothing for the factory.
- **Owner.** A Jira ticket has one assignee, and on a factory ticket that is Tessl. The owner is added as a watcher and mentioned in the `Owner:` line, so Jira notifies them. A ticket for a person is assigned to its owner. Owners are matched to Jira users by visible email, then through a map the repository keeps from Jira users to GitHub logins.
- **Ticket identity.** Each ticket carries a `tessl-finding-<finding id>` label for each finding it traces to, which is how a run finds a ticket whose create gave no answer.

### Configuration

Upstream's `orgId`, `projectId`, `DRY_RUN` and `FINDINGS_ASSIGNEE`, plus `JIRA_SITE`, `JIRA_PROJECT_KEY`, `JIRA_ISSUE_TYPE` and `JIRA_TESSL_ACCOUNT_ID` as `file-jira-ticket` defines them. Without `JIRA_TESSL_ACCOUNT_ID` the skill still resolves, ignores and hands findings to people, but files no ticket for the factory. The environment must provide `JIRA_EMAIL` and `JIRA_API_TOKEN`.

### Example loop

A weekly **Turn findings into tickets** action for `lyman-thorndike/position-keeper`. `jira-findings` is the Tessl environment that holds `JIRA_EMAIL` and `JIRA_API_TOKEN`. Keep `DRY_RUN` at `"true"` until a run or two read right, then set it to `"false"`.

```json
{
  "dependencies": {
    "lyman-thorndike-platform/jira-tickets": { "version": "0.2.0" }
  },
  "loops": {
    "learn-from-past-work": {
      "actions": {
        "findings-to-tickets": {
          "skill": "lyman-thorndike-platform/jira-tickets#findings-triage",
          "agent": "claude-code",
          "environment": "jira-findings",
          "inputs": {
            "orgId": "<org-id>",
            "projectId": "<project-id>",
            "DRY_RUN": "true",
            "JIRA_SITE": "lyman-thorndike-co.atlassian.net",
            "JIRA_PROJECT_KEY": "POS",
            "JIRA_TESSL_ACCOUNT_ID": "<Tessl app user's account ID>"
          }
        }
      },
      "schedules": {
        "weekly-findings-triage": {
          "cron": "0 6 * * 1",
          "action": "findings-to-tickets"
        }
      }
    }
  }
}
```

`POS` is a placeholder: use the key of the project the factory's `implement-jira` trigger reads.

## Jira API script

`skills/file-jira-ticket/scripts/jira_api.py` is the one dependency-free Jira Cloud REST client both skills use: `search-label`, `create` (with an Atlassian Document Format description and an optional `--dedupe-label` that never files a second ticket for the same label), `assign`, `add-label`, `link`, `issue`, `add-watcher`, `myself`, `permissions`, `user-search` and `assignable`. Its tests are in `tests/test_jira_api.py` at the repository root and run against a stub HTTP server with `pytest -q`.
