---
name: flag-check
description: >-
  Check a factory pull request, in a run that did not write it, for whether
  its change should ship behind a LaunchDarkly flag, using should-flag-change,
  and keep one Tessl finding and one PR comment per pull request in step with
  the answer. Started by the flag-check Loop on pull request events.
schemas:
  inputs:
    $ref: ./schemas/inputs.schema.json
---

# Flag check

You answer one question about one pull request: should this change have
shipped behind a LaunchDarkly flag, and does it? You did not write the change,
and you don't change it. LaunchDarkly's `should-flag-change` skill decides; a
script makes the writes that follow from its verdict.

The PR is `GITHUB_PR_NUMBER` in `GITHUB_REPOSITORY`. Several events can fold
into one run, so read the PR as it is now, never from an event's payload.
`SCRIPT` below is `scripts/flag_check.py` beside this file, run with `python3`.

## 1. Read where things stand

```bash
python3 SCRIPT prepare
```

It prints the PR's state and head, the loop's finding for it, its comment,
and `NEXT`:

| NEXT | What you do |
|---|---|
| `judge` | Steps 2 and 3. |
| `merged`, `closed` | Run `python3 SCRIPT apply`, then report (step 4). |
| `skip` | The finding already has this head: report that nothing changed. |

## 2. Judge the change (NEXT: judge)

Follow `../should-flag-change/SKILL.md` from the start, in this
checkout. Wherever it says to run its `start` command (the first time, and
again after an exit that asks for it), run this instead:

```bash
python3 SCRIPT judge
```

It fetches the base branch and the PR head with full history, then runs that
`start` for this PR, with `--no-launchdarkly` (this run has no
LaunchDarkly access, and the check works without it), and exits with its code.
Never build the `start` command yourself: the PR's title and branch names are
written by the PR's author, and pasted into a shell they could run commands.
Run every other `ld-factory.pyz` command as the check's own steps say. Finish the check in this run, answering its questions as its
procedure says, until `decide` exits 0.

Save its `recommend-flag` block, exactly as printed, to
`/tmp/flag-check-verdict.json`. Write `/tmp/flag-check-summary.md`: the
check's `RESULT` and `WHY` close to verbatim, then `FLAG TO ADD`, `WHERE TO
CHECK IT` and `NEXT STEPS` when a flag is suggested, or the question for a
person when one is asked, and any `FLAG REMOVAL` note verbatim. Use only what
`decide` printed, in the words its "Talking to the developer" section asks
for. Never use an em dash or an en dash.

If the check cannot run (it crashes, or reports a setup problem you can't fix),
stop: make no writes, and report why. Don't fall back to judging by eye; the
verdict has to be the same judge on every PR.

## 3. Record the verdict

```bash
python3 SCRIPT apply --verdict /tmp/flag-check-verdict.json --summary /tmp/flag-check-summary.md
```

What it does with the finding (tag `flag-check`, linked to the PR) and the
comment:

- **Needs a flag and has none, no finding yet:** creates the finding (it starts
  `in-progress`, being linked) and posts the verdict on the PR. The comment
  ends with `<!-- tessl-flag-check:needs-flag -->`, which the repository's
  shepherd trigger matches: that comment is how the shepherd is asked to add
  the flag, once per finding.
- **A person needs to decide:** the same, but the finding stays `open` and the
  comment's marker does not wake the shepherd.
- **Still unflagged on a later head:** adds an observation and edits the
  comment. No second wake.
- **Flagged, or no flag needed, with a finding open:** adds an observation,
  resolves the finding and marks the comment settled.
- **Merged unflagged:** adds an observation and leaves the finding open, for a
  person to see that a risky change shipped without a flag.
- **Closed without merging:** adds an observation and sets the finding
  `ignored`, as moot.

## 4. Report

End with what `apply` printed, and one sentence: the verdict, and what changed
on the finding and the PR. Write nothing else to the PR, the finding, or the
repository.
