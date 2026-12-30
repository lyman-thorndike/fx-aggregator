# lyman-thorndike-compliance/engineering-controls

The firm's engineering controls, as skills an agent loads while it writes code. Each one turns a rule we answer to into what it means for a pull request.

| Skill | Rules it carries | Use it when |
| --- | --- | --- |
| `best-execution` | FINRA 5310, MiFID II Art. 27, SEC Rule 606 | Changing order routing, venue rankings or the routing log |
| `algo-kill-switch` | SEC 15c3-5, MiFID II RTS 6 | Changing algos, order generation or pre-trade risk checks |
| `quote-throttling` | Venue message limits, MiFID II RTS 9 | Changing quoting frequency, skew or venue connectivity |
| `trade-audit-logging` | MiFID II RTS 25 clocks, record keeping | Writing code that creates, amends or cancels trades |
| `pipeline-change-control` | SOX ITGC change management | Editing pipelines, deploy jobs or the change-control gate |
| `marketing-disclosures` | FINRA 2210 | Changing pages or copy on the public site |
| `research-disclaimers` | FINRA 2241, SEC Regulation AC | Changing how research is published or distributed |
| `client-data-handling` | GLBA and Regulation S-P, GDPR | Working with client data in the portal or behind it |

## Rules

Skills load only when an agent decides one applies, so the controls whose breach does the most harm are also always-on rules, loaded into every session. Each points to the skill with the full detail.

| Rules file | What it holds | Skills it points to |
| --- | --- | --- |
| `rules/trading-controls.md` | Orders through `RiskGate.check(order)`, quotes through `QuoteThrottle.submit()`, no bypass or override path, kill-switch tests before merge | `algo-kill-switch`, `quote-throttling` |
| `rules/records-and-change.md` | Audit timestamps from `AuditClock.now()` in UTC, append-only trade audit records, the change-control gate on every production deploy | `trade-audit-logging`, `pipeline-change-control` |
| `rules/client-and-publishing.md` | Server-side entitlement checks, signed short-lived document URLs, erasure through the privacy workflow, required marketing and research disclosures | `client-data-handling`, `marketing-disclosures`, `research-disclaimers` |

The [control register](CONTROLS.md) lists every control the skills state, the regulation each cites, its owner, the eval scenarios that test it, the fixed values a rewording must not change, and the controls no scenario tests yet.

Install it with `tessl install lyman-thorndike-compliance/engineering-controls`.

## Where these came from

Each skill started in the repo of the team that wrote it: `order-router`, `algo-engine` and `market-maker` (electronic trading), `trade-booking` and `position-keeper` (markets), `ci-templates` (platform), and `www`, `research-portal` and `client-portal` (digital). Compliance Technology collected them here, checked each rule against the regulation text, and owns them now. The copies in those repos are older; teams should move to this plugin and delete their own.

## What the skills leave to each repo

The skills state the control and the evidence a pull request has to show. They don't depend on one repo's commands, paths or component names: how to run the kill-switch tests, where the venue-limits config lives, what the site calls its performance disclosure. Each repo documents those in its own README, CLAUDE.md or AGENTS.md. Where a repo has no way to run a required check, the agent says so in the PR rather than skipping the check.

### Firm-wide services the skills name

The few APIs the skills do name are firm-wide shared services, not one repo's components. A repo that uses one calls it rather than reimplementing it, and a repo that has no access to one says so in its PR. Building or extending a service itself, such as adding backoff to `QuoteThrottle`, is still work the skill that names it covers.

| API | Named by | What it is |
| --- | --- | --- |
| `RiskGate.check(order)` | `algo-kill-switch` | The single pre-trade risk check every order passes before it reaches a venue gateway |
| `KillSwitch.trigger(scope)` | `algo-kill-switch` | Cancels every working order in an algo, client, desk or firm-wide scope and blocks new ones |
| `QuoteThrottle.submit()` | `quote-throttling` | The one gate for outbound quotes, amends and cancels, enforcing each venue's rate limit |
| `AuditClock.now()` | `trade-audit-logging` | Audit timestamps from the host clock disciplined by the firm's UTC-traceable time service |
| `DocumentService.signedUrl(docId, ttl)` | `client-data-handling` | Signed, short-lived URLs for client documents, with a maximum TTL of 5 minutes |
| `Entitlements.assert(user, clientRef, action)` | `client-data-handling` | The server-side check that a user may take an action on a client's data |
| `PrivacyRequests.erase(clientRef)` | `client-data-handling` | The privacy workflow for erasure requests, which keeps the records the law requires |
| `RestrictedList.contains(issuer_id)` | `research-disclaimers` | The control room's restricted list, checked before research on a company is published |

## Not the `compliance` plugin in claude-plugins

The platform team's `claude-plugins` marketplace has a Claude Code plugin called `compliance`. That one vendors third-party GRC skills (SOX, PCI, DORA) as general guidance. This plugin is different: it's our own controls, written by the people accountable for them, versioned, reviewed and evaluated before each release, and published from this repo's CI.

## Changing a control

Open a PR against `plugins/engineering-controls/`. Compliance Technology reviews every change.

Before merge, the `review-plugin` check scores every PR that touches the plugin. Two reviewers, Tessl's quality review and the CAFE(S) review, score each skill on the branch and on main. The check fails when a skill scores below the reviewer's floor (85% for Tessl quality, 60% for CAFE(S)) or more than 5 points below its score on main, and when a skill main has cannot be scored on main. When both reviews pass, the eval scenarios run against the branch and against the version main last published, and the check fails when the evals do not finish or the branch averages more than 5 points below main. The scores are posted as a comment on the PR. Don't merge until the check passes.

A release is a version bump in `.tessl-plugin/plugin.json`; CI publishes it, with the eval scenarios in `evals/`, and skips the publish when that version is already in the registry. Every version bump adds an entry to [CHANGELOG.md](CHANGELOG.md) saying what changed and who approved it.
