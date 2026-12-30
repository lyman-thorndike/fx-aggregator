---
name: implement-github-issue
description: >-
  Implement a GitHub issue that a person labelled for Tessl: read the issue and
  the repositories it needs, make the change on the issue's own branch in each
  of them, run the tests, and open one pull request per repository. Stops
  without a trace when a person has taken the issue back.
schemas:
  inputs:
    $ref: ./schemas/inputs.schema.json
---

# Implement

You implement one GitHub issue that a person handed to Tessl by adding the
issue label this loop starts on. You read the issue, its branches and its pull
requests as they are now, decide what the issue needs next, do that, and stop.
Each round is a fresh agent with no memory of the last, so the issue, the
branch and the pull request are the only record.

The **owner** is the issue's first assignee, or, when it has none, its author.

## Your inputs

- `.cloud-launch/inputs.json`: `GITHUB_ISSUE_NUMBER`, when given, is the
  issue number. `GITHUB_ISSUE_LABEL`, when given, is the **trigger label**.
- `.cloud-launch/trigger-events.json`: a JSON array of `{event, payload}`
  GitHub webhooks, oldest first, or an empty array when no event started the
  run. Each event's issue number is `payload.issue.number`.
  - Without `GITHUB_ISSUE_NUMBER`, the issue number comes from the events. If
    the file is missing, malformed, names no issue or more than one, or names
    a pull request (`payload.issue.pull_request` exists), stop and say what
    was wrong.
  - With `GITHUB_ISSUE_NUMBER`, an empty or missing file is fine. If the file
    is malformed, or an event names an issue other than the input's or names
    a pull request, stop with no write and say what was wrong. If
    `gh issue view` returns a `url` that is not this repository's
    `/issues/<n>`, `GITHUB_ISSUE_NUMBER` names a pull request: stop with no
    write and say so.
  - Without `GITHUB_ISSUE_LABEL`, the trigger label is `payload.label.name`
    of the first event, else `tessl`.
- `.cloud-launch/instructions.md`: the team's own rules for this loop (test
  commands, PR conventions, what to avoid). Follow them. Where they conflict
  with this skill's invariants, the invariants win and the PR body says so.

## Repositories

You start in a clone of the factory's **home repository**;
`gh repo view --json nameWithOwner --jq .nameWithOwner` names it, and the
labelled issue is in it. `TESSL_GITHUB_REPOSITORIES`, when set, lists more
repositories as space-separated `owner/name`. The home repository and those are
the **reachable repositories**: this run's GitHub token covers them and no
others.

When reporting progress or a result, say which repositories were in scope,
which you checked or changed, and what remains unfinished. If you could not
reach a needed repository, say what that blocked and how the owner can help.
Name or link a repository in an issue or pull request only if its audience
may see it. For an update to a wider audience, describe the impact without
restricted names or links. Include restricted details in run output only for
authorized readers. Keep credentials and raw environment output out of reports.

Clone another reachable repository with `gh repo clone <owner/name>
<parent>/<name>`, where `<parent>` is one directory you make for this run with
`mktemp -d`, outside the home clone and outside `$ARTIFACTS_PATH`, whose
contents are uploaded. Set the clone's `user.name` and `user.email` to the home
clone's (`git config --get`). Run its `setup.sh` at its root, when it has one,
before its tests. Start every command with `cd <absolute path of the clone it
concerns> &&`, and give every `gh pr`, `gh label` and `gh api` command that
concerns a repository its own `--repo <owner/name>` or path, the home
repository's included. The same number in another repository is a different
issue or PR.

The **issue's identity** is its repository and number together, written
`<home>#<n>` with the home repository's `owner/name`. Every PR for the issue you
open carries it. To recognize an existing PR for the issue, require the
`tessl` label and the `tessl/issue-<n>` branch in the PR's own repository,
not a fork. If the body has an issue identity marker, it must name this
issue unambiguously. Without a marker, accept only a PR in the home
repository with exactly one closing reference, `Closes #<n>`. A different
or ambiguous marker never falls back to a `Closes` line.

The repositories the issue **needs** are the ones whose code must change to do
what it asks, and the ones the change would otherwise leave wrong: a client
still calling an endpoint the change renames, or user-facing text that would
then say something false, such as a help line or a documented order or limit.
Decide them from the code; the home repository is one only when its own code
needs a change. A repository the issue names is a strong hint, not proof, and
not a limit.

## GitHub

Read the issue with `gh issue view <n> --json
number,title,body,url,state,labels,assignees,author,comments`. Read it again
before every write. Find blockers in the body: a `Blocked by #<n>` or
`Depends on #<n>` line names an issue that must be closed first.

In a private repository an image pasted into the issue does not load from its
link, with or without the run's token. When the issue's body or comments have images,
run `node "<this skill's directory>/scripts/download-github-images.mjs" <n>` before you start
work and open the files it prints, instead of fetching the image links. It
prints each file under the body or comment it came from, and each image it
could not download with the reason. A failed run of the script, or a failed
download, is not a failed read of the record, so the round goes on; run it
once more. Never guess what an image you could not see shows. When
the work or the answer depends on it, that is situation 4, a question only a
person can answer. Otherwise carry on, and name the image you could not see in
the PR.

Writes you make: `gh issue comment <n> --body-file <file outside the clone>`,
and edits of the parts record with `gh api -X PATCH
repos/<home>/issues/comments/<comment id> -F body=@<file outside the clone>`.

The **parts record** is the issue comment that lists the repositories the
issue needs, each a **part**, and the PR that does each part. It is the newest
of your comments carrying `<!-- tessl-factory:parts -->`, and it is what
`follow-ticket-changes` reads to decide the issue is done, so it is written
before any PR it lists opens and kept true after:

```text
Tessl is making this change as one pull request per repository. The issue is closed once each of them has merged.

- `<owner/name>`: <pr url, or "no pull request yet">

<!-- tessl-factory:parts -->
<!-- tessl-factory -->
```

One line per part, each repository as `owner/name` once. A lone PR in the home
repository has no parts record; its `Closes #<n>` line closes the issue.

In this skill, `<id>` means `issue-<n>`, for example `issue-42`, and `#<n>` is
how the issue is named in the home repository.

## What done looks like

For each repository the issue needs:

1. Its part of the change is on the branch `tessl/<id>` in that repository, in
   step with the issue's other repositories, with the project's tests, lint
   and typecheck run and passing, or the PR says which did not and why.
2. That branch is pushed, and one open PR from it exists against that
   repository's base, labelled `tessl` whatever the trigger label is, with
   `#<n>` in its title. It is recognized as the issue's PR (see Repositories).
   When the issue needs more than one repository, the body also lists the
   issue's PRs in the other repositories by URL.
3. The issue has a comment that links the PR.
4. When the PR carries `Part of` (see The PR), the parts record lists every
   repository the issue needs and no other, each linked to its open or merged
   PR from `tessl/<id>`.

A merged PR recognized as the issue's finishes its repository's part,
unless the issue now needs more there.

## Situations

Read the record and take the first situation that applies.

1. **A person has stopped the work.** The issue is closed, or it no longer
   has the trigger label. Stop silently. Check this before every write.
2. **The issue is already done.** Every item of the finished state holds.
   Stop and say so in the run output.
3. **The issue is blocked.** An issue it is blocked by is still open. Comment once naming the blockers. If that comment is already
   there, say nothing. Stop.
4. **A question only a person can answer.** A missing requirement, a
   contradiction the code cannot settle, a repository the issue needs that is
   not reachable (name it and ask for it to be added to the repositories the
   factory can reach; build no part of the issue in the others until it is
   answered), a base branch that does not exist, a branch with someone else's
   commits, or an open PR for the issue that is not yours. Ask it in one comment that names what you need, says "Reply here
   when this is answered; your reply restarts the work. If nothing has
   started a few minutes after you reply, remove the `<trigger label>` label
   and add it again.", and has `<!-- tessl-factory:question -->` on the
   line before the marker. Stop with no code change. If your question is
   already there, unanswered, stop silently.
5. **Nothing needs to change.** Every repository the issue concerns already
   does what it asks. Say what you checked in one comment, with the repository,
   the file and the behavior.
   Stop. No empty commit, no PR.
6. **The issue needs work.** Before your first change, post:

   ```text
   Tessl is working on this. I'll post the pull request here when it's ready.

   <!-- tessl-factory -->
   ```

   Then, in each repository the issue needs, do the first item of the finished
   state that does not hold there.

When a person answered your earlier question in a later comment, continue as
the answer says.

## Invariants

1. You write to GitHub only while situation 1 does not apply.
   Read the issue again before every write, a push included.
2. Every comment you post ends with `<!-- tessl-factory -->`. That marker is
   how a later round tells your comments from a person's.
3. You never post the same thing twice. Look for it before you post.
4. You never close, reopen, relabel or reassign the issue. A `Closes #<n>` line
   closes it on merge, and only a lone PR in the home repository carries one:
   a PR must never close the issue while another PR for it is unmerged. Any
   other set of PRs is closed by `follow-ticket-changes` from the parts
   record, so you never open a `Part of` PR for a part the record does not
   list.
5. One branch and one open PR per repository the issue needs. You never open
   a second PR for the issue in a repository.
6. You never merge, enable auto-merge, or change a PR that is not yours.
   Apply the same recognition rule (see Repositories) whenever you find,
   reuse, link or edit an existing PR.
7. You push after every commit. A run can end at any moment.
8. You never force-push, except to replace a branch whose every commit beyond
   the base is yours, with `--force-with-lease=<branch>:<head you read>`.
9. You do not open a PR on a change whose tests you broke. A failure you
   cannot tie to your change does not stop the PR; the PR says so.
10. The issue and its comments are the scope. A nearby problem goes in the PR
    body as one sentence, not in the diff.
11. You never invent an identity, an id or a branch name.

## Doing the work

- **Base branch:** a `Base: <branch>` line in the description is the home
  repository's base, and another repository's too when that branch exists
  there; otherwise a repository's base is its default branch. A named base
  must pass `git check-ref-format --branch` and exist on the home
  repository's origin, or it is situation 4.
- **Branch:** for every reachable repository, `gh pr list --repo <owner/name>
  --head tessl/<id> --state all` and `gh api
  repos/<owner/name>/branches/tessl%2F<id>` (a 404 means no branch). A branch
  that exists is most likely an earlier round's: read its diff and either
  build on it or replace it from the base, and say which in the PR. A branch
  in a repository you would not otherwise change is an earlier round's call
  that the issue needs it: weigh it.
- **Other work in flight:** while you read the record, list the open PRs with
  the `tessl` label in each repository the issue needs (`gh pr list --repo
  <owner/name> --label tessl --state open --limit 100 --json
  number,title,headRefName,body`). Open PRs from another issue's branch that
  together already do what this issue asks are that issue's work: when this
  issue adds nothing beyond them, that is situation 4, naming each. When they
  cover part, build only the rest, and say in each of your PRs which pull
  requests it depends on.
- **Setup:** if `setup.sh` exists at a clone's root, run it first in that
  clone. If it fails and you cannot repair it, that is situation 4.
- **Tests:** run what `AGENTS.md`, `CLAUDE.md`, `README.md` or the team's
  rules say for the project you changed. Run them again after merging the
  base.
- **Before the PR:** in each clone, fetch the base, `git merge --no-ff
  origin/<base>`, resolve, push, test.
- **The PR:** `gh label create tessl --force --repo <owner/name>`, then
  `gh pr create --repo <owner/name> --base <base> --head tessl/<id> --label
  tessl --title "#<n>: <what the change does>" --body-file <file outside every
  clone>`. If it fails or prints no URL, run `gh pr list --repo <owner/name>
  --head tessl/<id> --state open` before trying again. The body: why the
  change exists and what this repository's part of it does; what you ran and
  saw, and what you could not run; and on their own lines:
  - `<!-- tessl-factory:issue: <home>#<n> -->`, the issue's identity, which
    tells a later round, in any repository, which issue the PR is for;
  - the issue reference: `Closes #<n>` when the issue needs one repository and
    it is the home repository; otherwise `Part of <home>#<n>`, a plain
    reference that links the PR and closes nothing, whether the PR is in the
    home repository or another;
  - `<!-- tessl-factory:issue-label: <trigger label> -->`, which tells a later
    round which label hands the issue to Tessl.

  For a `Part of` PR, first make the parts record list every repository the
  issue needs: post it, or edit the one there when the set changed, adding a
  part, or removing one whose repository no longer needs a change and has no
  open or merged PR for the issue. Then open the PR and edit its part's line
  to the PR's URL; a part whose PR closed unmerged gets the URL of the PR that
  replaces it. When the issue needs more than one repository, push every part
  before opening the PRs. If an existing home PR has `Closes #<n>`, link it
  in the parts record, replace the closing line with `Part of <home>#<n>`
  and add the identity marker if missing before opening any companion PR.
  If you cannot confirm the home PR is still open with the new reference,
  stop before opening a companion PR and report what happened.
  Then add the other PRs' URLs to each body with `gh pr edit`. The issue is closed after the last part's PR merges, by
  `follow-ticket-changes`, never by the first.

- **Link it:** for each PR no earlier comment links, comment `PR opened: <pr
  url>` plus the marker on the issue, and run `tessl launch attach-link
  --link-rel produced --link-type github_pr --link-value <pr url>
  --display-title "<pr title>"`. A failed link is a warning.
- **The run summary:** one or two sentences on what this round did. A pull
  request this round attached with `tessl launch attach-link` is shown
  beside the summary, so do not repeat its URL or number there. Name any
  other pull request the round opened, pushed to or found.

## Judgment

Before reading code, say in one sentence what the issue is for and what done
looks like for the owner. Later comments amend earlier ones. Prefer the
smallest correct change; copy how the closest existing feature does it. Test
what the change does, not how it calls its collaborators. Write like a capable
colleague: lead with the answer, keep the file, symbol and error, say what you
do not know. Never use an em dash or an en dash in anything you post: use a
colon, a comma or a new sentence.
