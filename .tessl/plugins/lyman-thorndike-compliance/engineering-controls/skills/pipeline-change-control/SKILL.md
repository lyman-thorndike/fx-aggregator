---
name: pipeline-change-control
description: Keep CI/CD pipelines inside the firm's SOX IT general controls for change management, including approved change requests, segregation of duties, emergency changes and audit evidence. Use when editing pipeline templates, deployment jobs, release workflows, branch protection, or the change-control gate in any repo.
---

# Pipeline change control

Our change-control gate is a SOX IT general control (ITGC) over change management. External auditors test it every year by sampling production deployments and asking for the evidence. Treat any change to it as a change to a financial control.

## What the control requires

For every production deployment of an in-scope system, we must be able to show:

1. **Authorised:** a change request (CR) exists and was approved before the deployment.
2. **Tested:** the build that was deployed passed its tests, and the artifact deployed is the artifact tested.
3. **Segregated:** the person who wrote the change did not approve it, and the PR approver is not the CR approver.
4. **Evidenced:** the CR, PR, approvals, test results and deployment record are linked and retained.

## Rules for pipelines

* **Every production deploy calls the gate.** Production jobs must call the firm's reusable change-control gate workflow before any deploy step. Don't copy its logic inline.
* **The gate checks the CR is approved and in its window**, the PR approver differs from the author and from the CR approver, and the artifact digest matches the tested build.
* **No bypass.** Never add an input, environment variable, label, branch pattern or `if:` condition that skips the gate, not even for "hotfixes" or "infrastructure only". Auditors look for exactly this.
* **Emergency changes use the emergency path the gate already has**: `change_type: emergency` with an emergency CR number. The gate lets the deploy through and opens a retrospective-approval task that must close within two business days. Don't build another one.
* **Deploy from main only**, with branch protection requiring review. Direct pushes to main or tags are not a release path.
* **Keep the evidence.** The gate writes a deployment record (CR, PR, approvers, commit, artifact digest, time) to the evidence store. Don't remove or skip that step, and don't shorten its retention (seven years).

## Changing the gate itself

Changes to the gate need review from **both Platform Engineering and IT Risk**; the gate's CODEOWNERS must require both. In the PR, say which part of the control the change affects and how auditors will see it.

## Review checklist

- [ ] Production jobs call the change-control gate before deploying
- [ ] No new way to skip the gate (inputs, labels, conditions, branches)
- [ ] Segregation of duties is still checked: author ≠ PR approver ≠ CR approver
- [ ] Emergency changes go through `change_type: emergency`
- [ ] The deployment record is still written to the evidence store
