---
name: trade-audit-logging
description: Write trade audit events that meet the firm's record-keeping rules and MiFID II RTS 25 clock-synchronisation requirements. Use whenever writing or reviewing code that creates, amends or cancels a trade or order, writes to the trade store, or sets timestamps on trading events.
---

# Trade audit logging

Every change to a trade or order must be reconstructable for the regulator and for internal audit, with a timestamp we can prove is traceable to UTC.

## The audit event

Write an audit event for every create, amend and cancel, **in the same database transaction** as the trade-store write. Never write it after commit, from a message listener, or "best effort": if the audit write fails, the trade write fails.

Every event carries:

| Field | Notes |
| --- | --- |
| `trade_id`, `version` | Amends create a new version; never update a trade row in place |
| `action` | `CREATE`, `AMEND`, `CANCEL` |
| `principal` | The user or service principal that made the change |
| `source_system` | Where the change came from |
| `event_ts` | UTC, from the synchronised clock, at the granularity below |
| `before`, `after` | The economic fields (price, quantity, side, instrument, counterparty id, settlement date) before and after the change |
| `reason` | Required for `AMEND` and `CANCEL` |

## Clocks and timestamps (MiFID II RTS 25)

Commission Delegated Regulation (EU) 2017/574 sets how far our business clocks may drift from UTC and how fine their timestamps must be:

| Trading activity | Max divergence from UTC | Timestamp granularity |
| --- | --- | --- |
| High-frequency algorithmic trading | 100 microseconds | 1 microsecond or better |
| Voice trading, RFQ needing a human response, negotiated trades | 1 second | 1 second or better |
| Any other trading activity (including other algorithmic trading) | 1 millisecond | 1 millisecond or better |

Firm standard: every service records `event_ts` to the microsecond, whatever its activity, so one schema meets the strictest row.

* Take timestamps from the host clock disciplined by the firm's UTC-traceable time service (PTP on trading hosts, NTP elsewhere), through `AuditClock.now()`. Never from a container's unsynchronised clock, the database server's `now()`, or a client-supplied time.
* RTS 25 Art. 4 requires us to show where in the system each timestamp is applied, and that the point stays consistent. Stamp once, at the point the event happens, and pass the value through; never re-stamp downstream.
* `AuditClock` exports its offset from UTC. Don't remove that metric: it's the evidence for the annual traceability review.

## What not to log

Client names, account numbers and free-text notes go only into the audit store, which is access-controlled and retained. Never write them to application logs, metrics labels or traces. Log the `trade_id` and let people look the rest up.

## Changing the audit schema

The audit event schema feeds transaction reporting and internal audit. Any change needs approval from Compliance Technology before merge: add `Compliance-Tech-approval:` with the ticket to the PR. Add fields; never remove or rename one.

## Review checklist

- [ ] Audit write is inside the same transaction as the trade write
- [ ] Amends create a new version; no in-place updates
- [ ] `event_ts` comes from `AuditClock.now()`, in UTC, to the microsecond
- [ ] No client names, account numbers or notes in application logs
- [ ] Schema changes are additive and carry Compliance Technology approval
