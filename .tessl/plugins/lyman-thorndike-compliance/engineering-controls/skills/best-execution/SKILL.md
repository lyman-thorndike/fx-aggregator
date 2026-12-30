---
name: best-execution
description: Apply the firm's best-execution controls (FINRA Rule 5310, MiFID II Article 27) to order-routing code. Use when changing venue selection, routing tables or venue rankings, smart order router logic, the routing decision log, internalisation, or anything that affects where or how a client order executes.
---

# Best execution

We owe clients best execution: FINRA Rule 5310 for US customers, and MiFID II Article 27 for EU clients. A routing change is a compliance change, and the firm has to be able to show a client or a regulator, on request, why any order went where it did.

## What the rules require of code

| Rule | What it means for the router |
| --- | --- |
| FINRA 5310(a)(1) | Use reasonable diligence to find the best market so the price is as favourable as possible. Factors: the character of the market (price, volatility, liquidity), the size and type of order, the number of markets checked, accessibility of the quotation, and the order's terms |
| FINRA 5310 .09 | A regular and rigorous review of execution quality, at least quarterly, security by security and by order type. It needs the routing data to be complete |
| MiFID II Art. 27(1) | All sufficient steps for the best possible result: price, costs, speed, likelihood of execution and settlement, size, nature. For retail clients, best result means **total consideration**: price plus venue, clearing, settlement and other third-party fees |
| MiFID II Art. 27(2) | No payment, discount or benefit for routing to a venue where it would breach the conflicts or inducements rules |
| SEC Rule 606 | Quarterly public order-routing reports, built from our routing log |

## Rules for the router

1. **Rank venues on total consideration first.** Price plus explicit costs (venue fee, clearing, settlement), then likelihood and speed of execution, then size and the order's terms. Rebates and payments from a venue are never a ranking input; they may only break an exact tie on total consideration, and the log must say so.
2. **Log every routing decision**, in the same code path that makes it, to the `routing_decisions` log. Every record carries:
   * `order_id`, `client_id`, `client_classification` (retail, professional, eligible counterparty) and `order_type`
   * `venues_considered`: each venue checked, with the price and size quoted, its fees and whether it was accessible
   * `chosen_venue` and `reason`: a machine-readable code (`BEST_TOTAL_CONSIDERATION`, `LIQUIDITY`, `CLIENT_INSTRUCTION`, `TIE_BREAK_REBATE` and so on) plus free text
   * `decision_ts`: the UTC timestamp from the synchronised clock (see `trade-audit-logging`)
   * the routing table version in force
3. **Client instructions win, and are logged.** If the client names a venue, route there and record `CLIENT_INSTRUCTION`; best execution still applies to the parts the instruction doesn't cover.
4. **Never drop venues silently.** If a venue is unreachable or excluded, record it in `venues_considered` with the reason.

## Changing venue rankings or routing tables

* A change to venue rankings or routing tables needs approval from the **Best Execution Committee** before release. Put the approval reference in the PR description as `BEC-approval: BEC-YYYY-NNN`, whether or not the repo's CI enforces it.
* Run the execution-quality comparison against the last quarter's orders and attach the output to the PR.

## Changing the routing log schema

The Rule 606 report and the quarterly execution-quality review both read the routing log. If you add, rename or remove a field in the routing decision schema:

1. Update the Rule 606 report queries in the same PR.
2. Update the execution-quality review queries in the same PR.
3. Never remove a field that a past quarter's report used; deprecate it.

## Running the checks

This skill says what must be checked, not how a given repo runs it. Find the repo's command for each check in its README, CLAUDE.md or AGENTS.md, Makefile, package.json or CI config. If the repo has none, say so in the PR and leave that checklist item open. Never skip a check, substitute a different one, or report a check as passing that didn't run.

## Review checklist

- [ ] Every routing path writes a `routing_decisions` record, including rejections and client-directed orders
- [ ] Ranking uses total consideration; rebates are not a ranking factor
- [ ] Changes to venue rankings or routing tables carry a `BEC-approval` reference
- [ ] Execution-quality comparison output is attached, or the PR says why it couldn't be run
- [ ] Schema changes update the Rule 606 and execution-quality queries in the same PR
- [ ] Tests cover a retail order where the cheapest price is not the best total consideration
