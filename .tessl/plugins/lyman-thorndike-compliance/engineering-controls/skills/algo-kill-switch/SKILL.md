---
name: algo-kill-switch
description: Keep execution algorithms inside the firm's market-access controls (SEC Rule 15c3-5, MiFID II RTS 6), including pre-trade risk checks, the kill switch and algo change approval. Use when changing algo logic, order generation, child-order slicing, risk limits, pre-trade checks or anything near order entry in any system that sends orders to a venue.
---

# Algo kill switch and pre-trade controls

Our algorithms give the firm market access, so they fall under SEC Rule 15c3-5 (market access) and, for EU venues, MiFID II RTS 6 (Commission Delegated Regulation (EU) 2017/589). The controls below are firm-wide and always on. Limit *values* are set per client, desk and instrument by Trading Risk; whether a check runs is never configurable.

## Pre-trade checks on every order

Every order an algo generates, parent or child, goes through the single pre-trade risk check (`RiskGate.check(order)`) before it reaches a venue gateway. There is no other path to a venue.

| Check | Rule | Rejects when |
| --- | --- | --- |
| Price collar | 15c3-5(c)(1)(ii); RTS 6 Art. 15(1)(a) | Price is outside the collar around the reference price, per order and over a rolling window |
| Maximum order value | RTS 6 Art. 15(1)(b) | Notional exceeds the instrument's limit |
| Maximum order volume | 15c3-5(c)(1)(ii); RTS 6 Art. 15(1)(c) | Quantity exceeds the instrument's limit |
| Maximum message rate | RTS 6 Art. 15(1)(d) | New, amend and cancel messages exceed the per-strategy limit |
| Duplicate orders | 15c3-5(c)(1)(ii) | Same side, instrument, size and price inside the duplicate window |
| Credit and capital | 15c3-5(c)(1)(i) | The client's aggregate exposure, including working orders, would exceed its credit limit |
| Restricted securities | 15c3-5(c)(2)(ii) | The instrument is on the restricted list for that client or the firm |
| Execution throttle | RTS 6 Art. 15(3) | The strategy has executed more than its repeat limit; it disables itself until a named trader re-enables it |

Count every order sent to a venue against the limits immediately (RTS 6 Art. 15(2)), including orders still awaiting acknowledgement.

## The kill switch

RTS 6 Art. 12 requires us to be able to cancel any or all unexecuted orders, on any or all venues, immediately.

* The kill switch (`KillSwitch.trigger(scope)`) takes a scope of one algo instance, one client, one desk or the whole firm, and must cancel every working order in that scope and block new ones. The firm standard is all cancels sent within one second.
* The kill switch must not depend on the algo itself: it works when the algo is hung, and it reaches venues directly through the gateway's cancel-on-disconnect.
* Any change to order generation, order state, or gateway connectivity must pass the kill-switch scope and timing tests before merge.

## Overrides and bypasses

Never disable, skip or weaken a check to get a test or a client order through. Fix the test data. A blocked order that genuinely needs to go out uses the override workflow (RTS 6 Art. 15(6)): one order, temporary, verified by Risk and authorised by a designated individual, all of which the workflow records. Don't add any other override path, flag or environment variable.

## Changing an algo

* A new algo, or a substantial change to one, needs a signed testing record from Trading Risk before deployment (RTS 6 Art. 5). Link it in the PR as `Algo-test-record: ATR-NNNN`.
* Release notes must say what changed, who changed it and who approved it: RTS 6 Art. 5 requires that record for every material change.
* Changes to limit logic need a test proving the limit rejects at the boundary, not just that a normal order passes.

## Running the checks

This skill says what must be checked, not how a given repo runs it. Find the repo's command for each check in its README, CLAUDE.md or AGENTS.md, Makefile, package.json or CI config. If the repo has none, say so in the PR and leave that checklist item open. Never skip a check, substitute a different one, or report a check as passing that didn't run.

## Review checklist

- [ ] No order reaches a gateway without `RiskGate.check`
- [ ] No new flag, config key or code path skips a check
- [ ] Kill switch scope and timing tests pass, run with the repo's own command
- [ ] Credit checks include working orders, not just fills
- [ ] PR links an `ATR-` testing record for any new or substantially changed algo
