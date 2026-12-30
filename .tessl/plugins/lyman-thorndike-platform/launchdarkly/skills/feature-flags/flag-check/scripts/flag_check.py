#!/usr/bin/env python3
"""The flag-check run's writes: the PR's facts, its finding and its comment.

Two commands, both reading GITHUB_REPOSITORY and GITHUB_PR_NUMBER from the
environment (or --repo/--pr):

  judge              Runs should-flag-change's `start` for that PR, passing
                     its title and refs as arguments, never through a shell.
  prepare            Reads the PR as it is now, the loop's finding for it and
                     the loop's comment on it, writes them to STATE_FILE, and
                     prints NEXT: judge, merged, closed or skip.
  apply [--verdict F --summary S]
                     Makes the writes STATE_FILE and the verdict call for:
                     create or observe the finding, set its state, post or
                     edit the PR comment. Prints a JSON result.

Only `gh` and `tessl` are called, without a shell. DRY_RUN=true prints the
writes instead of making them.
"""

import argparse
import json
import os
import subprocess
import sys
from datetime import datetime, timezone
from urllib.parse import parse_qs, urlparse

TAG = "flag-check"
MARKER = "<!-- tessl-flag-check"
WAKE_MARKER = "<!-- tessl-flag-check:needs-flag -->"
PERSON_MARKER = "<!-- tessl-flag-check:needs-person -->"
SETTLED_MARKER = "<!-- tessl-flag-check:settled -->"
ACTIVE = ("open", "in-progress")


def finding_link(finding_id):
    """A Markdown link to the finding's page in Tessl, or its ID as code when there's none."""
    if not finding_id or finding_id.startswith("("):
        return f"`{finding_id}`"
    api = os.environ.get("TESSL_API_BASE_URL", "https://api.tessl.io")
    host = urlparse(api).netloc or "api.tessl.io"
    web = host[4:] if host.startswith("api.") else host
    return f"[Tessl finding `{finding_id}`](https://{web}/go/findings/{finding_id})"
STATE_FILE = os.environ.get("FLAG_CHECK_STATE", "/tmp/flag-check-state.json")
DRY_RUN = os.environ.get("DRY_RUN", "false").lower() == "true"


def run(cmd, stdin=None):
    result = subprocess.run(cmd, input=stdin, capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit(f"{' '.join(cmd[:3])} failed ({result.returncode}): {result.stderr.strip()}")
    return result.stdout


def run_json(cmd, stdin=None):
    out = run(cmd, stdin)
    return json.loads(out) if out.strip() else {}


def now():
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def project():
    pid = os.environ.get("TESSL_PROJECT_ID")
    if not pid:
        sys.exit("TESSL_PROJECT_ID is not set: run inside a Loop run, or export it")
    return pid


# --- reads -----------------------------------------------------------------

def read_pr(repo, number):
    return run_json([
        "gh", "pr", "view", str(number), "-R", repo, "--json",
        "number,url,state,mergedAt,headRefOid,headRefName,baseRefName,title,body,labels",
    ])


def find_finding(pr_url):
    """The newest flag-check finding linked to this PR, in any state."""
    found, after = [], None
    while True:
        cmd = ["tessl", "finding", "list", "--project", project(), "--tag", TAG,
               "--limit", "100", "--json"]
        if after:
            cmd += ["--after", after]
        page = run_json(cmd) or {}
        for item in page.get("data", []):
            links = item.get("attributes", {}).get("links", [])
            if any(l.get("type") == "pull_request" and l.get("url") == pr_url for l in links):
                found.append(item)
        nxt = (page.get("links") or {}).get("next")
        if not nxt:
            break
        after = parse_qs(urlparse(nxt).query).get("page[after]", [None])[0]
        if not after:
            break
    if not found:
        return None
    found.sort(key=lambda f: f.get("attributes", {}).get("createdAt", ""))
    full = run_json(["tessl", "finding", "view", found[-1]["id"], "--json"])
    return full.get("data", full)


def find_comment(repo, number):
    pages = run_json(["gh", "api", "--paginate", "--slurp",
                      f"repos/{repo}/issues/{number}/comments"]) or []
    ours = [c for page in pages for c in page if MARKER in (c.get("body") or "")]
    return ours[-1] if ours else None


def observed_heads(finding):
    heads = set()
    for obs in finding.get("attributes", {}).get("observations", []):
        for line in obs.get("evidence", []):
            if line.startswith("flag-check: "):
                heads.add(line.split(" at ", 1)[-1].split()[0].strip("`"))
    return heads


# --- writes ----------------------------------------------------------------

def write(desc, cmd, payload=None):
    if DRY_RUN:
        print(f"DRY RUN would {desc}: {' '.join(cmd)}", file=sys.stderr)
        if payload is not None:
            print(json.dumps(payload, indent=2), file=sys.stderr)
        return {}
    return run_json(cmd, json.dumps(payload) if payload is not None else None) or {}


def observe(finding, line, extra=(), state=None):
    changes = {"observations": [{"observedAt": now(), "evidence": [line, *extra]}]}
    if state:
        changes["state"] = state
    write(f"update finding {finding['id']}",
          ["tessl", "finding", "update", finding["id"], "--file", "-", "--json"], changes)


def set_state(finding, state):
    write(f"set finding {finding['id']} {state}",
          ["tessl", "finding", "update", finding["id"], "--file", "-", "--json"], {"state": state})


def post_comment(repo, number, body):
    return write("comment on the PR",
                 ["gh", "api", "-X", "POST", f"repos/{repo}/issues/{number}/comments", "--input", "-"],
                 {"body": body})


def edit_comment(repo, comment, body):
    return write("edit the flag-check comment",
                 ["gh", "api", "-X", "PATCH", f"repos/{repo}/issues/comments/{comment['id']}",
                  "--input", "-"], {"body": body})


# --- the verdict -----------------------------------------------------------

def classify(verdict):
    """needs-flag, needs-person or pass, from a recommend-flag block."""
    if verdict.get("needs_human"):
        return "needs-person"
    if verdict.get("recommend") and verdict.get("verdict") in ("suggested", "reuse-existing"):
        return "needs-flag"
    return "pass"


def comment_body(kind, pr, summary, finding_id):
    head = pr["headRefOid"][:12]
    if kind == "needs-flag":
        return (
            f"### Flag check: this change should ship behind a LaunchDarkly flag\n\n"
            f"LaunchDarkly's `should-flag-change` check ran on `{head}`, in a run that did not write this code, "
            f"and found the change unflagged.\n\n{summary.strip()}\n\n"
            "**Please put the new behaviour behind the flag named above:** evaluate it through the repository's "
            "existing flag wrapper, pass a default that keeps today's behaviour, and keep the old code path "
            "reachable when the flag is off. Don't change what the PR does beyond that.\n\n"
            f"The next push is checked again, and this comment is updated. {finding_link(finding_id)}.\n\n"
            f"{WAKE_MARKER}"
        )
    if kind == "needs-person":
        return (
            f"### Flag check: a person needs to decide whether this change needs a flag\n\n"
            f"LaunchDarkly's `should-flag-change` check ran on `{head}` and could not settle it.\n\n"
            f"{summary.strip()}\n\n{finding_link(finding_id)} is open for a person.\n\n{PERSON_MARKER}"
        )
    return None


def settled_body(previous, text, finding_id):
    keep = previous.split(MARKER)[0].rstrip()
    return (f"~~{keep.splitlines()[0].lstrip('# ')}~~\n\n**Settled:** {text} "
            f"{finding_link(finding_id)}.\n\n{SETTLED_MARKER}")


def create_finding(pr, kind, summary, verdict):
    title = f"[flag-check] {pr['title']} ({pr['url'].split('/pull/')[0].split('github.com/')[-1]}#{pr['number']})"
    reasons = verdict.get("reasons") or []
    payload = {
        "schemaVersion": 1,
        "title": title[:250],
        "tags": [TAG, "configuration"],
        "observations": [{
            "observedAt": now(),
            "evidence": [
                f"flag-check: {kind} at `{pr['headRefOid']}` on [{pr['url']}]({pr['url']})",
                f"`should-flag-change` verdict `{verdict.get('verdict')}`, confidence `{verdict.get('confidence')}`",
                *[f"Reason: {r}" for r in reasons[:5]],
            ],
        }],
        "analysis": summary.strip() or "The change was judged to need a feature flag and has none.",
        "recommendation": (
            "Gate the new behaviour behind the LaunchDarkly flag the check names, evaluated through the "
            "repository's flag wrapper with a default that keeps today's behaviour, and keep the old path."
            if kind == "needs-flag" else
            "A person decides whether this change needs a flag, from the question the check printed on the PR."
        ),
        "expectedImprovement": "The change can be turned off in LaunchDarkly without a deploy if it misbehaves.",
        "links": [{"type": "pull_request", "url": pr["url"]}],
    }
    created = write("create a finding",
                    ["tessl", "finding", "create", "--project", project(), "--file", "-", "--json"], payload)
    return created.get("data", created) or {"id": "(dry run)", "attributes": {"state": "in-progress"}}


# --- commands --------------------------------------------------------------

def cmd_prepare(args):
    pr = read_pr(args.repo, args.pr)
    finding = find_finding(pr["url"])
    comment = find_comment(args.repo, args.pr)
    state = {"repo": args.repo, "pr": pr, "finding": finding, "comment": comment}
    with open(STATE_FILE, "w") as f:
        json.dump(state, f)
    fstate = finding and finding.get("attributes", {}).get("state")
    if pr["state"] == "MERGED":
        nxt = "merged"
    elif pr["state"] == "CLOSED":
        nxt = "closed"
    elif finding and fstate in ACTIVE and comment and pr["headRefOid"] in observed_heads(finding):
        # Without the comment the shepherd was never asked: judge again so apply posts it.
        nxt = "skip"
    else:
        nxt = "judge"
    with open("/tmp/flag-check-pr-body.txt", "w") as f:
        f.write(pr.get("body") or "")
    print(f"PR: {pr['url']} {pr['state']} head {pr['headRefOid']} base {pr['baseRefName']}")
    print(f"FINDING: {finding['id'] + ' ' + fstate if finding else 'none'}")
    print(f"COMMENT: {comment['id'] if comment else 'none'}")
    if nxt == "judge":
        print(f"JUDGE WITH: python3 {os.path.abspath(__file__)} judge")
    print(f"NEXT: {nxt}")


def cmd_judge(args):
    """Run should-flag-change's `start` on the PR from STATE_FILE, with no shell.

    The PR's title, base branch and head come from GitHub and are author-controlled,
    so they go to ld-factory.pyz as separate arguments, never through a command line
    an agent would paste into a shell.
    """
    with open(STATE_FILE) as f:
        pr = json.load(f)["pr"]
    pyz = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                       "..", "..", "should-flag-change", "ld-factory.pyz")
    # Full history of the base and the PR head: the check needs their merge base.
    subprocess.run(["git", "fetch", "--unshallow", "origin"], capture_output=True)
    fetched = subprocess.run(["git", "fetch", "origin", pr["baseRefName"], pr["headRefOid"]])
    if fetched.returncode != 0:
        sys.exit(f"git fetch of the base and head failed ({fetched.returncode})")
    argv = [sys.executable, os.path.normpath(pyz), "start", ".",
            "--base", f"origin/{pr['baseRefName']}", "--head", pr["headRefOid"],
            "--pr-title", pr["title"], "--pr-body-file", "/tmp/flag-check-pr-body.txt",
            "--no-launchdarkly"]
    sys.exit(subprocess.run(argv).returncode)


def cmd_apply(args):
    with open(STATE_FILE) as f:
        st = json.load(f)
    repo, pr, finding, comment = st["repo"], st["pr"], st["finding"], st["comment"]
    head = pr["headRefOid"]
    fstate = finding and finding.get("attributes", {}).get("state")
    active = bool(finding) and fstate in ACTIVE
    result = {"pr": pr["url"], "head": head, "finding": finding and finding["id"], "actions": []}

    if pr["state"] == "MERGED":
        if active:
            observe(finding, f"flag-check: merged unflagged at `{head}`")
            result["actions"].append("observed merge; finding stays open for a person")
        result["outcome"] = "merged"
    elif pr["state"] == "CLOSED":
        if active:
            observe(finding, f"flag-check: closed without merging at `{head}`; nothing shipped", state="ignored")
            if comment:
                edit_comment(repo, comment, settled_body(comment["body"], "the PR was closed without merging.", finding["id"]))
            result["actions"].append("closed finding as moot (ignored)")
        result["outcome"] = "closed"
    else:
        if not args.verdict:
            sys.exit("apply on an open PR needs --verdict (the recommend-flag block as JSON)")
        with open(args.verdict) as f:
            verdict = json.load(f)
        summary = open(args.summary).read() if args.summary else ""
        kind = classify(verdict)
        result["verdict"] = verdict.get("verdict")
        result["outcome"] = kind
        if kind == "pass":
            if active:
                observe(finding, f"flag-check: pass at `{head}`",
                        [f"`should-flag-change` verdict `{verdict.get('verdict')}`"], state="resolved")
                if comment:
                    edit_comment(repo, comment, settled_body(
                        comment["body"], f"the check passed on `{head[:12]}` (`{verdict.get('verdict')}`).", finding["id"]))
                result["actions"].append("resolved finding")
        elif active:
            observe(finding, f"flag-check: {kind} at `{head}`",
                    [f"`should-flag-change` verdict `{verdict.get('verdict')}`"])
            body = comment_body(kind, pr, summary, finding["id"])
            if not comment and body:
                # The first post failed after the finding was created: post it now. The
                # shepherd hasn't been asked yet, so this is still its only wake.
                post_comment(repo, pr["number"], body)
                result["actions"].append("posted the missing comment")
            elif comment and body:
                # Keep the marker the comment was posted with: an edit fires no new wake.
                old = WAKE_MARKER if WAKE_MARKER in comment["body"] else PERSON_MARKER
                edit_comment(repo, comment, body.replace(WAKE_MARKER, old).replace(PERSON_MARKER, old))
                result["actions"].append("observed again; no new wake")
        elif finding and fstate == "resolved":
            observe(finding, f"flag-check: {kind} again at `{head}`", state="open")
            if comment:
                edit_comment(repo, comment, comment_body(kind, pr, summary, finding["id"])
                             .replace(WAKE_MARKER, PERSON_MARKER))
            result["actions"].append("reopened finding for a person; no new wake")
        elif finding and fstate == "ignored":
            observe(finding, f"flag-check: {kind} at `{head}`")
            result["actions"].append("observed on an ignored finding; left ignored")
        else:
            new = create_finding(pr, kind, summary, verdict)
            result["finding"] = new.get("id")
            if kind == "needs-person":
                set_state(new, "open")
            post_comment(repo, pr["number"], comment_body(kind, pr, summary, new.get("id")))
            result["actions"].append("created finding and commented" +
                                     ("; the comment wakes the shepherd" if kind == "needs-flag" else ""))
    print(json.dumps(result, indent=2))


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY"))
    p.add_argument("--pr", default=os.environ.get("GITHUB_PR_NUMBER"))
    sub = p.add_subparsers(dest="cmd", required=True)
    sub.add_parser("prepare")
    sub.add_parser("judge")
    a = sub.add_parser("apply")
    a.add_argument("--verdict")
    a.add_argument("--summary")
    args = p.parse_args()
    if not args.repo or not args.pr:
        sys.exit("GITHUB_REPOSITORY and GITHUB_PR_NUMBER are required")
    {"prepare": cmd_prepare, "judge": cmd_judge, "apply": cmd_apply}[args.cmd](args)


if __name__ == "__main__":
    main()
