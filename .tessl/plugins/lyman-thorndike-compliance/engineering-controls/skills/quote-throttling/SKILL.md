---
name: quote-throttling
description: Keep market-making quotes within venue message-rate limits, order-to-trade ratios (MiFID II RTS 9) and the firm's stale-data rules. Use when changing quote throttling, message rates, order-to-trade ratio handling, quoting frequency, skew or spread updates, quote cancellation, market data handling, or venue connectivity in any market-making system.
---

# Quote throttling

Every venue caps how many messages we may send and how many orders we may send per trade. EU venues must enforce a maximum ratio of unexecuted orders to transactions (MiFID II RTS 9, Commission Delegated Regulation (EU) 2017/566), and RTS 6 Art. 15 requires our own maximum-message limits. Breaching a venue's limits gets us throttled, charged excess-messaging fees, or suspended as a market maker.

## The limits

Venue limits live in the repo's venue-limits config, one entry per venue and segment:

```yaml
XLON:
  max_msgs_per_sec: 300           # per session
  max_order_to_trade: 100         # rolling, per instrument per day
  warn_at: 0.8                    # firm standard: alert at 80% of any limit
```

Never hard-code a limit, and never raise one without the venue's rulebook reference in the PR. The nightly OTR report flags any instrument above 80% of its venue's ratio; quoting logic should back off before that, not after.

## Rules for quoting code

1. **One gate for all outbound messages.** New quotes, amends and cancels all go through `QuoteThrottle.submit()`, which enforces the venue's rate limit. Don't call the gateway directly.
2. **Coalesce updates.** Never send more than one quote update per instrument per 5 ms. When skew or a fair value moves several times inside that window, send only the latest.
3. **Count everything.** Amends and cancels count toward the message rate and the order-to-trade ratio. A quote that is replaced without trading still counts.
4. **Pull quotes on stale data.** If the market data feeding an instrument's fair value is older than 500 ms, cancel its quotes and stop quoting until data is fresh. Never keep quoting on old prices.
5. **Throttle means shed, not queue.** When the throttle is full, drop superseded updates. An unbounded queue just delays the burst.
6. **Back off on venue warnings.** On a venue throttle or reject for message rate, widen the coalescing window for that venue and alert the desk.

## Testing

* Unit tests for any quoting change must show that 100 skew updates in 5 ms produce one outbound quote.
* Replay a busy trading day through the repo's replay harness and check the report: message rate and order-to-trade ratio per venue must stay under `warn_at`.
* Test the stale-data path: freeze the feed and assert quotes are cancelled within 500 ms plus one tick.

## Running the checks

This skill says what must be checked, not how a given repo runs it. Find the repo's command for each check in its README, CLAUDE.md or AGENTS.md, Makefile, package.json or CI config. If the repo has none, say so in the PR and leave that checklist item open. Never skip a check, substitute a different one, or report a check as passing that didn't run.

## Review checklist

- [ ] All outbound messages go through `QuoteThrottle`
- [ ] No hard-coded venue limit; venue-limits config changes cite the venue rule
- [ ] Coalescing at 5 ms per instrument is preserved
- [ ] Stale market data (over 500 ms) pulls quotes
- [ ] Replay report attached for changes to quoting frequency
