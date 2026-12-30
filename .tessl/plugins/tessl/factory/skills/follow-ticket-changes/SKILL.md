---
name: follow-ticket-changes
description: >-
  Keep Tessl's issue work in step with what people do: cancel runs when a
  person takes an issue back, close the pull request when an issue ends, wake
  the issues it was blocking, wake an issue when a person answers Tessl's
  question, tell a person in Linear why their reply or new session changed
  nothing, and cancel runs when a Tessl pull request closes. Works with
  Linear and with GitHub Issues, stops Tessl's work when a person assigns a
  Jira issue away from Tessl, and, when a person moves a Jira issue assigned
  to Tessl to a Done status, closes its pull requests and wakes the Jira
  issues it was blocking.
schemas:
  inputs:
    $ref: ./schemas/inputs.schema.json
---

# Follow ticket changes

A person did something to an issue or pull request that Tessl is working on.
You read what happened, cancel runs, close a pull request, post a short note or
wake an issue, and stop. You never change code. Each round is a fresh agent
with no memory of the last; the issue, the pull request and the runs are the
only record.

## Your inputs

- `.cloud-launch/inputs.json`:
  - `TICKET_CHANGE` names what happened: `taken-back`, `issue-ended`,
    `replied`, `session-opened` or `pr-closed`.
  - The **subject input**, when given, names what the change concerns:
    `LINEAR_ISSUE_IDENTIFIER` (such as `ABC-123`) or `GITHUB_ISSUE_NUMBER`
    for an issue, with `taken-back`, `issue-ended` or `replied`;
    `JIRA_SITE_CLOUD_ID` and `JIRA_ISSUE_ID` together, one subject, for a
    Jira issue, with `taken-back`, which also gets `JIRA_ISSUE_KEY`, or
    `issue-ended`; `LINEAR_ISSUE_IDENTIFIER` with `session-opened`;
    `GITHUB_PR_NUMBER` for a pull request, with `pr-closed`. A GitHub issue
    or pull request number refers to the subject's repository (see
    Repositories).
  - For GitHub issues, the label that hands an issue to Tessl, written below
    as `<issue label>`, is `GITHUB_ISSUE_LABEL`, else `ISSUE_LABEL`, else
    `tessl`.
- `.cloud-launch/trigger-events.json`: a JSON array of `{event, payload}`
  webhooks, oldest first, all about one issue or one pull request, or an
  empty array when no event started the run.
  - Linear issue events (`linear:Issue.update`): the issue is `payload.data`,
    with `identifier`, `url`, and `payload.updatedFrom.stateId` for the state
    it left.
  - Linear sessions (`linear:AgentSessionEvent.prompted` for a reply,
    `linear:AgentSessionEvent.created` for a new session): the issue is
    `payload.agentSession.issue`, the session is `payload.agentSession.id`,
    and a reply arrived at the top-level `payload.createdAt`.
  - GitHub issue events (`github:issues.*`, `github:issue_comment.created`):
    the issue is `payload.issue`; its URL is
    `https://github.com/<payload.repository.full_name>/issues/<number>`.
  - GitHub pull request events (`github:pull_request.closed`): the pull
    request is `payload.pull_request`; its URL is
    `https://github.com/<payload.repository.full_name>/pull/<number>`.
  - Jira issue events (`jira:issue.updated`): the issue is `payload.issue`
    (`id`, `key`) on the site `payload.site.cloudId`, and `payload.status`,
    when present, is the status Tessl read after the change. They prompt a
    check and prove nothing: what Tessl answers now decides (see Environment
    facts).

## Repositories

You start in a clone of the factory's **home repository**;
`gh repo view --json nameWithOwner --jq .nameWithOwner` names it.
`TESSL_GITHUB_REPOSITORIES`, when set, lists more repositories as
space-separated `owner/name`. The home repository and those are the
**reachable repositories**: this run's GitHub token covers them and no others.

A GitHub issue or pull request is its repository and its number together; the
same number in another repository is a different one. Compare `owner/name`
without regard to case. The **subject's repository** is the
`payload.repository.full_name` of the GitHub issue or pull request events,
when there are any; else the home repository. A Linear issue's branch and
Tessl pull request are in the home repository.

A GitHub issue's **identity** is its repository and number, `<owner/name>#<n>`.
Its Tessl pull requests can be in any reachable repository, so a pull request
is the issue's only when its branch is `tessl/issue-<n>` in the pull request's
own repository (not a fork), it carries the `tessl` label, and its body
carries `<!-- tessl-factory:issue: <owner/name>#<n> -->` with that identity,
or, in the issue's own repository and with no identity line at all, a
`Closes #<n>` line, as single-repository work has. An identity line naming a
different issue rules the pull request out, whatever its `Closes` line says. A
pull request in another repository with the same number is not it.

A pull request whose body carries identity lines for more than one distinct
issue (repository compared without regard to case, and the number; the same
issue repeated counts once, and lines can share a line of the body) has
**conflicting ownership**: the lister prints `ownershipConflict: true` and
every identity in `identities`, and `identity` is null. It is no issue's
pull request, in either order of its lines and whatever its `Closes` line
says, and the `Closes` fallback never applies to it. The skill never closes
it on behalf of an issue, cancels runs on the strength of an ownership it does not have, counts
it as a merged part, or reads it as a part's pull request, so a part whose
pull request has conflicting ownership stays not done. Name it in the run
output with its identities. Cleanup the pull request's own closing triggers is
unchanged.

Stop with no write and say what was wrong when:

- `.cloud-launch/inputs.json` is missing or malformed, or `TICKET_CHANGE` is
  not one of the five;
- more than one subject input is given, or the one given does not fit
  `TICKET_CHANGE`, or only one of `JIRA_SITE_CLOUD_ID` and `JIRA_ISSUE_ID` is
  given;
- there is no subject input, and the events file is missing or malformed, or
  the events name no issue or pull request, or more than one;
- there is a subject input, and the events file is malformed or an event
  names a different issue or pull request;
- the subject is a GitHub issue or pull request whose repository is not
  reachable: name the repository;
- `GITHUB_ISSUE_NUMBER` names a pull request: `gh issue view` returns a `url`
  that is not its repository's `/issues/<n>`;
- there is a subject input and no events, and the subject is not one the
  triggers start on:
  - any change: a Linear issue not delegated to Tessl;
  - `session-opened`: anything but a Linear issue;
  - `taken-back`: a Linear issue whose state type is not `backlog` or
    `triage`, or a GitHub issue whose latest `labeled` or `unlabeled` event
    for `<issue label>` is not `unlabeled` (read the events with
    `gh api --paginate repos/<owner>/<repo>/issues/<n>/events`);
  - `issue-ended` or `replied`: a GitHub issue without `<issue label>`;
  - `pr-closed`: a pull request that is still open, is not from a `tessl/`
    branch in its own repository, or lacks the `tessl` label;
- there are events, and an event does not fit `TICKET_CHANGE`.

With a subject input, an empty or missing events file is fine: the input names
the issue or pull request. Read a Linear issue's URL from the issue itself; a
GitHub issue's or pull request's URL is
`https://github.com/<owner/name>/issues/<n>` or `/pull/<n>` in its
repository.

A Linear issue's **start state**, written `<start state>`, is its team's first
state of type `unstarted` by `position` (`team { states { nodes { name type
position } } }`). It is often, not always, named Todo. Name it by its own name
whenever you tell a person to move an issue.

An issue's **branch** is `tessl/<identifier lowercased>` for Linear (for
example `tessl/abc-123`) and `tessl/issue-<number>` for GitHub. Its **Tessl
pull requests** are the open pull requests from that branch with the `tessl`
label: for a Linear issue, in the home repository; for a GitHub issue, the
ones the pull request lister prints for the branch (see Environment facts)
that are the issue's by identity (see above, a pull request with conflicting
ownership is no issue's), in any reachable repository. A
GitHub issue can have several, one per repository, and
it is not ended or taken back until the people who own it say so: the merge
or close of one of them says nothing about the others.

## What done looks like

Read the issue or pull request as it is now, then take the section for
`TICKET_CHANGE`. In each, take the first situation that applies.

### `taken-back`

A person moved a Linear issue to Backlog or Triage, removed `<issue label>`
from a GitHub issue, or changed a Jira issue's assignee.

For a Jira issue, the take-back helper makes the decision and every write,
and only for a run a Jira assignee change started. When `trigger-events.json` holds no
`jira:issue.updated` event, the Jira subject inputs alone authorize nothing:
stop with no write, and say in the run output that a Jira take-back needs the
assignee change that starts the run. Otherwise run the Jira take-back helper
(see Environment facts) once. It reads Tessl's records of the
issue and what Jira says now, and, when a person assigned the issue away from
Tessl, stops the work of every direct assignment still pending on the issue
and posts one note on the issue saying how to hand it back. Report the line it prints.
Exit 3 (Tessl's again) and exit 4 (uncertain) wrote nothing: stop with no
write. Make no write of your own for a Jira issue, and do not run it again in
the same round. The rest of this section is for Linear and GitHub issues.

1. **It is Tessl's again.** Linear: delegated to Tessl in a state of type
   `unstarted` or `started`. GitHub: open, with `<issue label>`. Stop with no
   write.
2. **It is taken back.** Cancel the runs on the issue and on each of its Tessl
   pull requests. Then post the note below, unless Tessl's newest comment on the
   issue, not counting replies in a session thread, is already that note. A person who moves the issue back within
   seconds is correcting a slip, so each write here follows a read taken just
   before it, never an earlier read or the event's `payload.data.state`:
   - Linear: run the take-back script (see Environment facts). It makes every
     one of these writes, posting `Stopped: this issue left Tessl's queue, so
     Tessl cancelled its runs. To hand it back, delegate it to Tessl and move
     it to <start state>.` and then ending the issue's open Tessl sessions.
     Make none of these writes any other way in this round: no `tessl launch
     cancel`, `curl` or GraphQL of your own, and no retry of a write the
     script warned about.
   - GitHub: take the issue's Tessl pull requests from the pull request
     lister's output for its branch, in every repository it read. Read the
     issue again just before each write and write only while it is still
     taken back. The note is `Stopped: the <issue label> label
     was removed, so Tessl cancelled its runs. To hand it back, add the label
     again.` When the pull request lister exits 1, cancel the runs on the
     issue alone, name the repository it could not read in the run output,
     and post the note.

### `issue-ended`

A person moved a Linear issue to a state of type `completed`, `canceled` or
`duplicate`, closed a GitHub issue with `<issue label>`, or moved a Jira issue
to a status in Jira's Done category. A Jira issue takes its own section below.

1. **It is not ended.** Linear: its state type is none of those three. GitHub:
   it is open. Stop with no write.
2. **It is ended.** An ended issue has two jobs, and the round is done only
   when both are. For a GitHub issue, start with the two reads they rest on:
   the pull request lister's output for its branch, and the issue listing
   for its repository (see Environment facts).
   - **Its pull requests close.** Cancel the runs on the issue and on each of
     its Tessl pull requests (never one with conflicting ownership: leave it
     open and name it in the run output), then close each one still open with the note
     `Closed: <issue url> is <state>.`, only while the issue is still ended.
     A merged pull request is never touched.
     - GitHub: take the issue's Tessl pull requests from the pull request
       lister's output for its branch. Close each open one with this one
       command, which reads the issue just before it closes the pull request
       and posts the note in the same call:

       ```sh
       if [ "$(gh issue view <n> --repo <owner/name> --json state --jq .state)" = CLOSED ]; then
         gh pr close <pr> --repo <pr's owner/name> --comment "Closed: <issue url> is closed. <!-- tessl-factory -->"
       else
         echo "the issue does not read closed: stop closing"
       fi
       ```

       Run it once per pull request, filled in with that pull request's
       number and repository, and close a pull request no other way: its
       `--comment` is the note, so never also run `gh pr comment`. When it
       prints that the issue does not read closed, stop closing. When the
       lister exits 1, name the repository it could not read in the run
       output and close none.

     - Linear: for each one, read the issue and the pull request again; while
       the issue is still ended and the pull request still open, comment
       `Closed: <issue url> is <state>.` on it, `<state>` being the Linear
       state's name, and close it. A Linear issue with more than one Tessl
       pull request cannot be told apart from another issue's: name them in
       the run output and close none. Then end the issue's open Tessl
       sessions (see Ending open sessions).
   - **The issues it was blocking wake.** Wake every issue it was blocking
     that is ready (see Unblocking), whatever the first job found to close.
     For a GitHub issue, its dependents come from that issue listing, and the
     run output says how many open issues the listing returned and which of
     them name the ended issue, even when none do.

### `issue-ended` for a Jira issue

A person moved a Jira issue to a status in Jira's Done category, whatever it
is named, while it read assigned to Tessl. A resolution edit or a duplicate
link alone is not an end. Every decision on the issue's runs and pull
requests rests on the issue-end check (see Environment facts), run again just
before each write; the event's `payload.status` and the issue's text decide
nothing. Waking the issues it was blocking rests on the Jira wake helper's own
reads, not on the check.

1. **It is not ended, or Tessl cannot tell.** The check exits 3 or 4: the
   issue was reopened, reassigned, unassigned, or something could not be
   confirmed, such as no retained Tessl work on it. Cancel no run and close no
   pull request. Still run the Jira wake helper once, as "The issues it was
   blocking wake" in 2 says, then stop. Exit 1: end the round failed, with no
   write.
2. **It is ended.** The check exits 0 and prints the status name, the
   issue's URL and its pull requests.
   - **Its runs stop.** Cancel each pending run on the issue's URL whose `id`
     the check lists in `launchRunIds` (invariant 2). Leave every other run
     on the issue's URL running: an Agents picker launch on the same issue
     shares its URL and skill, but it is not the direct assignment's work. A
     Shepherd run on a pull request is not linked to the issue, so this run
     cannot cancel it. It stops writing once its own check reads the issue
     Done; when the closed pull request still has the `tessl` label and a
     `tessl/jira-` branch, the `pr-closed` round the close starts also
     cancels it.
   - **Its pull requests close.** Close only the pull requests the check
     lists; any other open pull request on a `tessl/jira-` branch is not
     provably this issue's, so name it in the run output and leave it. For
     each one, run the check again and go on only while it still exits 0 and
     still lists that pull request; then read the pull request
     (`gh pr view <url> --json state`) and go on only while it is `OPEN`.
     Comment `Closed: <issue url> is <status name>.` from a body file, using
     the status name and issue URL that last check printed, and close it with
     `gh pr close` and no `--comment`. A merged or closed pull request is
     never touched.
   - Jira shows the end on the issue's own Tessl task: the canceled run ends
     it. Nothing else is written to Jira.
   - **The issues it was blocking wake.** Run the Jira wake helper (see
     Environment facts) once, whatever the first two jobs found. It reads
     Tessl's records and what Jira says now about the ended issue, each issue
     it blocks and each of their blockers, makes the decision and every
     write, and wakes each blocked issue that is ready. Report the lines it
     prints. Exit 3 and exit 4 wrote nothing; exit 1 ends the round failed.
     Make no write of your own for a dependent, and do not run it again in
     the same round.

### `replied`

A person replied in Tessl's Linear agent session, or commented on an open
GitHub issue with `<issue label>`.

1. **It is not Tessl's.** Linear: not delegated to Tessl, or its state type is
   not `unstarted` or `started`. GitHub: closed, or without `<issue label>`.
   Stop.
2. **No question is waiting.** Tessl's newest comment on the issue does not
   contain `<!-- tessl-factory:question -->`. Stop.
3. **The question is unanswered.** No comment from a person is newer than the
   question, and for Linear the reply in the event, when there is one, is not
   newer either. Stop.
4. **The question is answered.** Read the issue again, apply 1 to 3 to that
   read, and wake the issue.

A Linear reply that stops at 1 to 3 gets an answer in its session (see
Answering a session), unless another run has it, as `session-opened` 2 says:
then write nothing, since that run may own the session. Otherwise the answer
says what this reply did not start, and the one move that would make Tessl
act. For example:

- not delegated: Tessl works only on issues delegated to it; delegating the
  issue to Tessl and moving it to <start state> asks Tessl to check it;
- Backlog or Triage: the issue is parked, so this reply did not start work
  on it; moving it to <start state>, with Tessl as its delegate, asks Tessl
  to check it again;
- Completed, Canceled or Duplicate: the issue is closed; moving it to <start
  state> asks Tessl to check it again;
- no question waiting, or still unanswered: this reply did not start work,
  because Tessl acts on a reply here only when it answers a question Tessl
  asked; when Tessl has a pull request open for the issue, comment there to
  ask for a change. Say nothing about other runs or moving the issue (see
  What a session answer never claims).

### `session-opened`

A person opened a Tessl agent session on a Linear issue, by delegating the
issue or mentioning Tessl. The webhook has already posted a `Received` thought
and moved nothing. Opening a session does not start Implement; only an issue
event does. Implement can run before or after this round on the same issue.

1. **The session already says where the issue stands.** Its `status` is
   `awaitingInput`, `complete` or `error`, or Tessl's latest activity in it is
   an `elicitation`, `response` or `error`. Stop with no write.
2. **Another run has it.** A run on the issue other than yours is pending
   whose skill is neither follow-ticket-changes nor shepherd, and that acts
   on the issue or its session: Implement, or a Loop of the project's own
   that works the issue. Stop with no write. A run that only reads or
   reports on the issue, such as an audit or a report, does not have it.
3. **It is not Tessl's.** Not delegated to Tessl, or its state type is
   `backlog`, `triage`, `completed`, `canceled` or `duplicate`. Answer why
   Tessl is not working on it and the one move that would make it, as under
   `replied`.
4. **Delegated, with no run.** Answer from the record: in <start state> with
   an open blocker (an `inverseRelations` issue of type `blocks` whose state
   type is not `completed`, `canceled` or `duplicate`), name the blockers and
   say they must finish before the issue can proceed; in a `started` state,
   name what you find: a pending shepherd run, Tessl's pull request, or its
   waiting question. Otherwise stop with no write and end the run at once,
   since Implement may be queued behind you (see What a session answer never
   claims).

### Answering a session

Answer only the event's `payload.agentSession.id`; with no event, say in the
run output that there is no session. Read it first (`agentSession(id) { issue
{ identifier } status }`): a failed read is a failed outcome, and a session of
another issue is not answered. Post one activity of one to three plain
sentences for someone who has never seen Tessl: an `elicitation` restating
Tessl's waiting question and where to answer when the issue is still Tessl's
(a reply that stopped at 3, or a `session-opened` answer at 4), otherwise a
`response`, which ends the session. A reply that stopped at 1, or a session
opened at 3, gets a `response` even when Tessl's newest comment is a question.
Moving an issue to <start state> asks Tessl to check it; it does not clear an
open question or replace a pull request, so never promise more.

### What a session answer never claims

Both a `replied` and a `session-opened` round run on the issue's lane, so
Implement can be queued behind yours with no launch run yet: an empty pending
list is unknown queue state, not proof that nothing was dispatched. So, in
either path, a session answer never says Tessl has no run on the issue or
promises that one starts, and never tells a person to move an issue that is
delegated to Tessl in an `unstarted` or `started` state, beyond restating
where Tessl's waiting question asks to be answered. A state name or an
earlier Tessl comment never shows a run is going either: say Tessl is
working on the issue only when a run on it is pending.

### Ending open sessions

Read the issue's `agentSessions`. For each of the Tessl app's (its
`appUser.id` is your `viewer { id }`) that is not dismissed and whose `status`
is not `complete` or `error`, `stale` included, post one `response` saying in
a sentence that the work stopped and why: the issue left Tessl's queue, or it
is `<state>`. A failed post is a warning.

### `pr-closed`

A pull request on a `tessl/` branch with the `tessl` label closed, in any
reachable repository. Every read and write of that pull request is in its
own repository; an open pull request with the same number in another
repository is not touched.

For every pull request the trigger sends, first look up the runs linked to
its exact URL and cancel the eligible ones (invariant 2). Then take the
issue-tracker actions below that apply. When you cannot identify the issue's
tracker, skip only those issue actions. Read two things before you decide:

- **Its comments and body**, with
  `gh pr view <n> --repo <owner/name> --json comments,body`: Tessl's comments
  are the ones ending with `<!-- tessl-factory -->`.
- **Whether it merged**: when its branch (the event's
  `payload.pull_request.head.ref`) is `tessl/issue-<n>`, from this pull
  request's row in the pull request lister's output for that branch, which
  also carries its identity and `Closes` lines. Never read its merge state
  with `gh pr view`.

1. **It merged, or Tessl closed it.** Tessl closed it when it has a Tessl
   comment starting `Closed:`. Cancel the runs on the pull request. A pull
   request with a `Closes #<n>` line is closed by GitHub on its merge and needs
   nothing more. A pull request whose row has `ownershipConflict: true` names
   no issue: take no issue action, name it and its `identities` in the run
   output, and stop. When it merged and its body carries a GitHub issue's identity
   (`<!-- tessl-factory:issue: <owner/name>#<n> -->`) with no `Closes` line,
   the issue may now be done:
   - Its **parts record** is the newest Tessl comment on the issue carrying
     `<!-- tessl-factory:parts -->`, which `implement-github-issue` writes:
     one ``- `<owner/name>`: <pull request url, or no pull request yet>``
     line per repository the issue needs. Every such line is a part,
     whatever follows the repository.
   - A part is done only when the pull request its line links is the
     issue's (see Repositories) and shows `merged: true` in the pull request
     lister's output for the issue's branch, `tessl/issue-<n>` with the
     issue's number from the identity line. A part with no pull request yet,
     or whose linked pull request is open or closed without merging, is not
     done, even when another pull request of the issue's in that repository
     merged earlier. A linked pull request with conflicting ownership is not
     the issue's, so its part is not done.
   - The issue is done when it is open with its label, its parts record lists
     this pull request's repository, and every part is done. Its label is the
     one this pull request's body names in a
     `<!-- tessl-factory:issue-label: <label> -->` line, else `<issue label>`.
     Then read
     the issue again; while it is still open, post `Closed: all parts of this
     change have merged.` followed by one ``- `<owner/name>`: <merged pull
     request url>`` line per part when Tessl has not already posted that note,
     and either way close the issue as completed
     (`gh issue close --reason completed`). Rounds for the issue's other pull
     requests can post the same note at the same moment, so after posting
     always list the copies by id:
     `gh api repos/<owner/name>/issues/<n>/comments --paginate --jq '.[] | select(.body | startswith("Closed: all parts")) | .id'`.
     Ids grow with each comment and copies can share a timestamp, so compare
     ids: when any copy's id is lower than yours (the number at the end of
     the URL `gh issue comment` printed), delete yours
     (`gh api -X DELETE repos/<owner/name>/issues/comments/<your id>`), so
     only the first stays.
   - Otherwise leave the issue open and name in the run output the parts that
     are not done. When the lister exits 1, leave the issue open and name the
     repository it could not read.

   Rounds for the issue's other pull requests can run beside yours and each
   reads GitHub for itself, so decide merge state from the lister's output
   alone (see Environment facts). A merge never stops the runs on the issue's
   other pull requests. Stop.

2. **A person closed it without merging.** Cancel the runs on this pull
   request only; the issue's other pull requests stay active. When its row has
   `ownershipConflict: true` it names no issue: post nothing on any issue, name
   it and its `identities` in the run output, and stop. Otherwise read the issue
   its body names, by its `Closes` line or its identity, and the pull request
   again. A failed read of either: post nothing. If the pull request is no
   longer closed, or has a Tessl comment starting `Closed`, stop. Then:
   - **The issue has ended.** Linear: its state type is `completed`,
     `canceled` or `duplicate`. GitHub: it is closed. Linear closes the pull
     requests of an issue a person ends, under that person's account, so this
     close follows the issue's end. Post `Closed: <issue url> is <state>.`
     (`<state>` as in `issue-ended`) and no try-again note.
   - **The issue is still open, or the body names no issue.** An open
     read can be stale, so read the issue again, up to five times, 10 to 30
     seconds apart, and take the bullet above if it reads ended. Then post
     `Closed without merging. To try again, <how>.` `<how>` comes from the
     issue the body names: `move ABC-123 to <start state>` for Linear,
     `remove the <issue label> label from <owner/name>#<n> and add it again`
     for GitHub, naming the issue's own repository, which is the pull
     request's only for a `Closes #<n>` line, and `assign <key> to Tessl`
     for a Jira issue the Jira issue helper (see Environment facts) confirms
     is open, or `assign <key> to yourself and then back to Tessl` when Tessl
     already owns it. Otherwise leave out the second sentence.

If the record fits no situation in its section, say what you found in the run
output and stop.

## Unblocking

A dependent of the ended issue is **ready** when:

- **Linear:** it is delegated to Tessl, its state type is `unstarted` (Implement
  returns a blocked issue it holds to that state, so a held issue qualifies), and
  none of its blockers has a state type other than `completed`, `canceled` or
  `duplicate`. Its dependents are the ended issue's `relations` of type
  `blocks`; a dependent's blockers are its `inverseRelations` of type
  `blocks`.
- **GitHub:** it is open, has `<issue label>`, names the ended issue in a
  `Blocked by #<n>` or `Depends on #<n>` line of its body, and every issue
  those lines name is closed. Its dependents are among the open issues with
  `<issue label>` in the ended issue's repository (see Environment facts).

Read each dependent and its blockers again just before you wake it. Name each
one in the run output as woken, skipped with the reason, or failed.

## Invariants

1. You never change code, branches, or an issue's text, assignee or delegate.
   Your only writes are run cancellations, the comments, session activities
   and pull request closes above, closing a GitHub issue as completed under
   `pr-closed`, deleting your own copy of its all-merged note when an earlier
   copy is there, and wakes.
2. You cancel only implement and shepherd runs: a run whose
   `attributes.config.skillRef` names a skill with `implement` or `shepherd`
   in its name. Every other run, other follow-ticket-changes runs included,
   is left alone. You never cancel your own run, the one whose `id` is
   `TESSL_LAUNCH_RUN_ID`, whatever its `skillRef` says.
3. Every comment you post ends with `<!-- tessl-factory -->`; a session
   activity does not. You never post the same note twice.
4. A decision to write rests on a read taken just before the write.
5. A failed or refused cancellation or comment is a warning in the run
   output, not a failed outcome; carry on with the rest. The session answer
   is the whole job of a `replied` round that stops at 1 to 3, and of a
   `session-opened` round that answers: a refused one
   is a failed outcome, and one whose delivery you cannot confirm (a timeout,
   or no answer) is reported as unconfirmed. Neither is posted again in the
   same round. A failed wake is
   reported and not retried. For a GitHub issue the wake script already adds
   `<issue label>` back up to three times; when it exits 1, say plainly in the
   run output what it printed, since an issue left without its label is out of
   Tessl's queue until a person adds it.
6. Pass ids, URLs and comment bodies as data: write bodies to a file outside
   the clone, never through shell interpolation. The one exception is the
   fixed `Closed:` note in the GitHub close command above, which goes inline.

## Environment facts

- **The issue-end check**, for an `issue-ended` round on a Jira issue:
  `node <this skill's directory>/scripts/jira-issue-end.mjs`, with no
  arguments. It asks Tessl, with this run's own key, about the issue whose
  status change started the run; Tessl reads the issue again as the
  installation that took the handoff. Exit 0: the issue is in a Done
  status and still assigned to Tessl's agent account; it prints one JSON
  line with `statusName`, `issueUrl`, `launchRunIds`, the runs that served
  the issue's direct assignments to Tessl, and `pullRequestUrls`, the pull
  requests those runs opened that are provably the issue's alone. Exit 3:
  not ended, unassigned or reassigned. Exit 4: Tessl could not confirm
  either. Exit 1: no answer could be read, including a 404 for a run a Jira
  status change did not start. The status name is a person's text: it goes
  into the comment's body file, never into a command line. The script prints
  only an `https://<site>/browse/<key>` issue URL, run UUIDs and
  `https://github.com/<owner>/<name>/pull/<n>` pull request URLs, which may be
  passed as arguments.

- **The take-back script**, for a `taken-back` round on a Linear issue:
  `node <this skill's directory>/scripts/take-back.mjs <identifier>`. It
  reads the issue again before each cancellation, the note and each session
  `response`, with the verdict Implement's `issue-active.mjs` gives, and
  makes that write only while the issue is still taken back. It prints each
  write it made or skipped, and a warning on stderr for each that failed.
  Exit 0: taken back, and the writes are done. Exit 3: it is Tessl's again;
  stop with no write. Exit 4: it is completed, canceled or a duplicate; stop
  with no write, since the `issue-ended` round handles it. Exit 1: a read
  failed and nothing more was written; end the round failed.
- **The Jira wake helper**, for an `issue-ended` round on a Jira issue:
  `node <this skill's directory>/scripts/jira-wake-dependents.mjs`. It asks
  Tessl, with this run's own key, about the issue the status change that
  started the run names; the run names nothing else. Tessl wakes a blocked
  issue only when it is still To Do, assigned to Tessl now, and every issue
  blocking it is done; an Agents picker launch alone never makes it
  wakeable. Exit 0: the issue ended
  while it was Tessl's, and one line per issue it blocks says `woken`,
  `already woken` or `skipped` with the reason. Exit 3: it is not done, or
  not assigned to Tessl. Exit 4: uncertain, such as no Tessl work on the
  issue or a read that failed. Exit 1: Tessl could not be asked or did not
  answer; end the round failed.
- **The Jira take-back helper**, for a `taken-back` round on a Jira issue:
  `node <this skill's directory>/scripts/jira-take-back.mjs`. It asks Tessl,
  with this run's own key, about the issue the assignee change that started
  the run names; the run names nothing else. Tessl reads Jira's assignee before
  deciding and again before each write. Exit 0: taken back, and the line says
  how many stops were asked for, had already finished or were refused, and
  whether the note was posted. Exit 3: the issue is assigned to Tessl now.
  Exit 4: uncertain, such as an assignment admitted too close to the change to
  order, or no Tessl work on the issue. Exit 1: Tessl could not be asked or
  did not answer; end the round failed. A pull request the withdrawn work
  opened needs nothing from you: Shepherd asks Tessl before each write and is
  refused once the issue is assigned to anyone else.
- **The Jira issue helper**, for a `pr-closed` round whose pull request body
  names no Linear or GitHub issue:
  `node <this skill's directory>/scripts/jira-closed-pr-issue.mjs`. It asks
  Tessl about the Jira issue Tessl opened the closed pull request for; the
  comment at the top of the script says what it prints and what each exit
  means.
- **The pull request lister**, for a GitHub issue's pull requests:
  `node <this skill's directory>/scripts/list-branch-pull-requests.mjs tessl/issue-<n>`,
  with the GitHub issue's number. In each reachable repository it reads the
  pull requests from that branch under the repository's own owner (another
  owner's fork is not listed), open and closed, to the last page, and prints
  one JSON object: `collectedAt`, `branch`, `repositories`, and
  `pullRequests`, each with `repository`, `number`, `url`, `state` (`open` or
  `closed`), `merged`, `headRepository`, `labels`, `identity` (the
  `<owner/name>#<n>` its identity lines name when they all name one issue,
  else null), `identities` (every distinct issue they name), `ownershipConflict`
  (true when `identities` holds more than one) and `closes` (the numbers its
  `Closes` lines name). It decides nothing: which of them are the issue's is
  the rule under Repositories. Exit 1: something could not be
  read; nothing is printed, and stderr says what. Take a GitHub issue's pull
  requests, and whether each is open or merged, from its output alone, never
  from a `gh pr list`, `gh pr view` or `gh api` check of your own, which can
  read an error message as a value.
- **The wake script**, for a GitHub issue:
  `node <this skill's directory>/scripts/wake-github-issue.mjs <owner/name>#<n> --label "$label"`.
  It removes `<issue label>` and adds it back as two calls, then reads the
  issue until the label is back, adding it again up to twice. Exit 0: woken.
  Exit 3: the issue is closed or lacks the label; nothing written. Exit 1:
  the wake did not happen, and it prints whether the label is still on, off,
  or unknown.
- Every run started by an event about an issue or pull request is linked to
  its URL. `tessl launch list --link-type
  <linear_issue|github_issue|github_pr|jira_issue> --link-value <url> --status pending
  --limit 100 --json` lists them in `.data[]`, each with an `id` and
  `attributes.config.skillRef`. When your own run carries the queried link,
  it is pending and in that list; its id is in the `TESSL_LAUNCH_RUN_ID`
  environment variable. `tessl launch cancel <id> --json` cancels one.
  The URL is the full one, repository included, so the runs of a pull
  request with the same number in another repository are not in the list.
  A cancelled run stops where it is; what it pushed stays on the branch, and
  Implement reads it if the issue comes back.
- To wake a Linear issue, update its state with `issueUpdate(id, input:
  {stateId})`: for `replied`, to the team's first state of type `unstarted`
  (lowest `position`); for a dependent, to the state it already has. The
  update is what starts Implement. Wake a GitHub issue with the wake script
  only: removing `<issue label>` and adding it back in one `gh` command
  leaves it off.
- Linear: every call goes to `$LINEAR_API_URL/graphql` with
  `Authorization: Bearer $LINEAR_TOKEN`; never call `api.linear.app`
  directly. A response with `errors` is a failed call. Write comments with
  `commentCreate(input: {issueId, body})` and session activities with
  `agentActivityCreate(input: {agentSessionId, content: {type, body}})`.
  Linear does not always return the latest state at once: an issue that ended
  seconds ago can still read as open, including on a dependent's blocker list.
- GitHub: `gh issue view`, `gh issue comment --body-file`,
  `gh issue close --reason completed`,
  `gh pr list --head <branch> --state open` (a Linear issue's pull requests;
  a GitHub issue's come from the pull request lister), `gh pr view`,
  `gh pr comment --body-file` and `gh pr close`, each with
  `--repo <owner/name>` of the issue or pull request it concerns; `gh api`
  paths use that `owner` and `name`, never the `{owner}`/`{repo}`
  placeholders, which name the clone.
- The issue label is data, never command text. Read it into a variable with
  `label=$(jq -r '.GITHUB_ISSUE_LABEL // .ISSUE_LABEL // "tessl"' .cloud-launch/inputs.json)` and
  pass it only as `"$label"`, as the wake script's `--label "$label"` above
  and the issue listing below do.
- A GitHub dependent names its blocker as `#<n>`, in the ended issue's
  repository; a dependent and the issues its lines name are in that
  repository too.
  `gh api --paginate -X GET "repos/<owner/name>/issues" -f state=open -f labels="$label" -f per_page=100 --jq '.[] | select(.pull_request | not) | {number, url: .html_url, body}'`
  lists every one of that repository's open issues with the label, page by
  page, which is where the dependents a wake can start are.
- Tessl's own comments end with `<!-- tessl-factory -->`; a question also
  carries `<!-- tessl-factory:question -->`.
- Nothing runs this skill again for the same event. A dependent you skip stays
  where it is until a person moves it.

## Judgment

The webhook is a hint; the record as you read it decides. A comment from a bot
or from Tessl is never an answer; a short reply such as "yes, go ahead" is, and
Implement decides whether it is enough. A blocker that reads open but is the
issue that just ended is a stale read: read it again, up to five times, 10 to
30 seconds apart, before you skip the dependent. A branch with the expected
name from a fork is not in the issue's or pull request's own repository.
