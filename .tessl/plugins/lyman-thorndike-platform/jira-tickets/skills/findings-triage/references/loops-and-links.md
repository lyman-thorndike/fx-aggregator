# Loops, launch history and links

How `findings-triage` and `findings-cleanup` read the project's Loops, a Loop's sandbox launches, and the links they put in tickets, findings and reports.

These reads need a Tessl CLI that contains both the native Loop reads (`c67bc3b741`) and the native Loop operations (`06e3843599`). Record `command -v tessl` and `tessl --version` in the report. Accept only the native responses described below; any other response is a failed read, whatever produced it.

## Findings

- List each state in its own pass: `tessl finding list --project <projectId> --state open --limit 100 --json`, then the same with `--state in-progress`.
- Page a pass by taking the `page[after]` query value from its `links.next`, URL-decoding it, and running the same command with the same project, state and limit and `--after <decoded cursor>`, until `links.next` is null. A failed page, a next link with no cursor, or a cursor already followed ends the pass as a failed read.
- `tessl finding view <id> --json` gives one finding in full, with its observations and links. Each observation has `observedAt`, `evidence`, and optionally `loopId` and `runId`.

## The project's Loops

- `tessl loop list --project-id <projectId> --all --json` reads every page and prints `data[]`, each with its public Loop `id`, its `attributes` and a row `webUrl`, plus `meta.count`. Its top-level `links` object has `self`, `next` and `prev` all null by design; the CLI has already followed every page.
- `tessl loop view <loop id> --json` gives one Loop at `data.id` and `data.attributes`, with no web URL.
- `attributes` holds `label`, `key`, `status`, `workspace`, `archivedAt`, `archivedReason`, `actions[]` (each with its row `id`, `name`, `skill`, `status`, `instructions` and `inputs`) and `triggers[]` (each with `kind`, `name`, `action`, `overrides`, and for an event trigger `on[]` and `when`). A trigger runs the action whose `name` equals its `action`.
- A non-zero exit, unparseable output, a `data` that is not an array, a `meta.count` that is not the length of `data`, a row without a string `id`, or a row whose `attributes` fail the checks below is a failed read. It establishes nothing about the project's Loops; never skip the row that failed and read the rest.
- Each Loop's `attributes` has a string `status`, an `archivedAt` that is null or a string, a `workspace.id` string, and `actions` and `triggers` that are arrays of objects. Each action has a string `name`, `skill` and `status`. Each trigger has a string `kind`, `name` and `action`; an event trigger (`kind: event`) also has an `on` that is a non-empty array of strings, a `when` that is absent or an object, and an `overrides` that is an object.
- A detail read is usable only when it exits zero, `data.id` equals the public Loop id you asked for, `data.attributes.project.id` is the input `projectId`, `data.attributes.workspace.id` is the expected workspace, and its `actions` and `triggers` pass the same checks. A detail read that fails any of these is a failed read of that Loop.
- A successful read with an empty `data` means the project has no Loops this run can see. Archived Loops are not listed.
- **The expected workspace** is the `data.attributes.workspaceId` of this run's own record, `tessl launch view "$TESSL_LAUNCH_RUN_ID" --json`, whose `data.attributes.project.id` must be the input `projectId`. Every listed Loop's `attributes.workspace.id` must equal it. Without a run id, or when that read fails or names another project, the expected workspace is unknown.
- A 404 for the project means only that this run cannot view it.

## The Loop that recorded an observation

An observation's `loopId` is the row id of the action that recorded it. A Loop holds one or more actions, so that id is not always a public Loop id.

1. Find the Loop in the full project list whose `attributes.actions[].id` includes it. Use that Loop's public `id` for `tessl loop view`, and its label or key, status and `archivedAt` to describe it.
2. If no listed Loop has it, or the listed Loop's detail read is not usable, read `tessl api '/experimental/loops/<loopId>/sandbox-runs?page[size]=1'` with the recorded id. It answers for an archived Loop, or one in a deleted project, that this run's workspace can view. Attribute its row, archive state and launches to the observation only when `meta.loopId` equals the id you asked for and `meta.workspaceId` equals the expected workspace. Its `meta.label`, `archivedAt` and `archivedReason` are the row's historical metadata: say so when you report them. Report the Loop archived when `archivedAt` is set. The endpoint gives no active or paused status: without a usable detail read, leave that unknown.
3. A failed read, a 404, an unknown expected workspace or a mismatched id or workspace establishes neither archive nor absence: report the source as unreadable, with the recorded id and what failed. When no listed Loop holds the action, never guess which Loop does, and never attribute another action's work to it.

## A Loop's sandbox launches

- Recent launches: `tessl api '/experimental/loops/<loopId>/sandbox-runs?sort=-createdAt&page[size]=20'`. Check `meta.loopId` against the Loop you asked for. Each `data[].id` is a sandbox launch id; `attributes` has `createdAt`, the platform `status` and the agent's `outcome`.
- When a Loop has more than one action, a row's `attributes.triggerNames` name the triggers that launched it, and each trigger's `action` names its action. When a row's triggers do not settle which action launched it, leave per-action coverage unverified.
- To cover an interval, read with `sort=-createdAt&sort=-id`, so equal timestamps page in a fixed order. The first page's API origin is `TESSL_API_BASE_URL`; with it unset, the interval is unverified. Follow each `links.next`: it must parse as a URL with that origin and the exact path `/experimental/loops/<loopId>/sandbox-runs`, and carry one `page[after]` cursor not seen on an earlier page. Pass its pathname and complete query, unchanged, as one quoted argument to `tessl api`. Check `meta.loopId` and `meta.workspaceId` against the Loop and the expected workspace on every page, and that `data` is an array of rows with a string `id` and `attributes.createdAt`. Read until a page's oldest row is older than the start of the interval, or `links.next` is null. A failed page, a malformed body or next link, or a repeated cursor leaves the interval unverified.
- Use only rows whose `createdAt` falls inside the interval, and count each `data[].id` once, however many pages repeat it.
- A launch completed when `attributes.status` is `completed` and `attributes.outcome.status` is `succeeded` or `no_action`. When `outcome` is absent, `tessl launch view <id> --json` can supply it, only when its `data.id` equals that launch id and its own status and outcome qualify. A failed, `needs_input` or still unknown outcome is not a completed launch.
- Never use `tessl loop runs` for these questions: it lists automation runs, not sandbox launches. Never build a launch link from an automation run id.

## Links

- A finding's page is `<origin>/orgs/<orgId>/findings-v2/<finding id>`.
- A launch's page is `<origin>/go/launch-runs/<runId>`, with the observation's own `runId`, even when that launch is older than any page you read. An observation without a `runId` gets no launch link.
- `<origin>` is the scheme and host of a `webUrl` from `tessl loop list`; use only those, not its path. With no Loop listed, or no readable `webUrl`, use the scheme and host of `TESSL_FRONTEND_URL`, the run's web app for its region. An API host is not a web origin.
- If no origin can be verified, build no link. In `launch-result.json` set a finding's `url` to the empty string and name the finding by its id in its `reason`; in the report, give the finding, Loop and launch ids and the evidence. A ticket needs the links its `What this change addresses` section carries, so file none.
