The `trade-audit-logging` and `pipeline-change-control` skills have the full detail of these controls.

* Take audit timestamps in UTC through `AuditClock.now()`. Never from a container's unsynchronised clock, the database server's `now()`, or a client-supplied time.
* Trade audit records are append-only: write an audit event for every create, amend and cancel, amends create a new version, and a trade row is never updated in place.
* Every production deploy calls the firm's reusable change-control gate workflow before any deploy step. Don't copy its logic inline.
* Never add an input, environment variable, label, branch pattern or `if:` condition that skips the gate. Emergency changes use `change_type: emergency` with an emergency CR number.
* The gate writes a deployment record to the evidence store. Don't remove or skip that step, and don't shorten its retention (seven years).
