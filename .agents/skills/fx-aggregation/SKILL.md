---
name: fx-aggregation
description: How FX liquidity aggregation works and the terms the desk uses for it. Use when working on provider price streams, the aggregated book, order routing, last look or provider scorecards in fx-aggregator.
---

# FX liquidity aggregation

## The problem it solves

The desk gets prices for spot FX from several liquidity providers (LPs): banks and
non-bank market makers. Each LP streams executable prices: "I'll sell you up to 5 million
EUR/USD at 1.08432". No single LP always has the best price or enough size. The aggregator
combines all the streams into one book per currency pair, so the desk always sees, and
can trade at, the best prices on offer across every provider.

## Prices and quoting

- A **currency pair** is written BASE/QUOTE. EUR/USD 1.08432 means 1 euro costs
  1.08432 dollars. Amounts are in the base currency unless a ticket says otherwise.
- The **bid** is the price an LP buys the base currency at; the **ask** (or offer) is the
  price it sells at. The ask is always above the bid. The difference is the **spread**.
- A **pip** is the standard price increment: 0.0001 for most pairs, 0.01 for JPY pairs.
  Prices are quoted to a tenth of a pip (5 decimal places, or 3 for JPY pairs).
- Typical spreads for major pairs in normal conditions are a fraction of a pip to about
  one pip. They widen at the daily rollover (5 pm New York), around data releases and
  when the market is thin.
- LPs quote **ladders**: several price levels for increasing size, each worse than the
  last. For example 1 million at 1.08432, 3 million at 1.08434, 5 million at 1.08437.
- Each quote carries a **quote ID** and is valid only until the LP sends the next one.

## The aggregated book

- For each pair, the book merges every LP's ladder into one list of bids (highest first)
  and one list of asks (lowest first). Each level keeps which LP it came from.
- The **top of book** is the best bid and best ask across all LPs. The aggregated spread
  is often tighter than any single LP's.
- A **crossed** book (best bid above best ask, because two LPs disagree) or a **locked**
  book (equal) happens in real feeds. The aggregator must not show a crossed price as
  tradeable. Desks usually drop the stale side or the outlier LP.
- **Stale** quotes are dropped. If an LP hasn't updated a pair for longer than its
  configured staleness limit, its levels leave the book.

## Routing orders

- **Sweepable** liquidity can be taken across several levels and LPs in one order: a
  10 million buy might fill 4 million from one LP and 6 million from two others.
  Routing walks the ask side from the best price until the size is filled.
- **Full amount** liquidity is quoted for a single fill of the whole size by one LP.
  It can't be split. Some LPs offer only one or the other.
- The result of an order is a **volume-weighted average price** (VWAP) across its fills.
- Routing should prefer LPs with a good scorecard when prices are equal or near-equal,
  not only the raw best price.

## Last look

- Many LPs have **last look**: when an order hits their price, they may wait a short
  **hold time** (typically a few to a few hundred milliseconds) and then accept or
  reject it, for example because the market moved.
- A rejected fill leaves the aggregator to re-route the rest of the order to the next
  best price, which is usually worse. The cost of that is **slippage**.
- Some LPs offer **firm** liquidity with no last look, often at slightly wider spreads.

## Provider scorecards

The desk judges LPs on how they actually behave, not only the prices they show:

- **Fill ratio**: fills divided by orders sent. A low ratio means the shown prices
  aren't real.
- **Reject rate** and **hold time**: how often and how long last look holds orders.
- **Price improvement / slippage**: fill price against the price shown when the order
  was sent.
- **Market impact (markout)**: how the mid price moves in the seconds after a fill.
  If the price reliably moves against the desk, the LP is trading on information.
- **Top-of-book share**: how often an LP is at the best bid or ask.

Scorecards drive who gets order flow. Poor LPs can be throttled or switched off per pair.

## Making the mocks believable

- Give each mock LP a personality: tight but rejects often, wide but firm, fast
  updates on majors but slow on crosses, and so on. The scorecards only tell a story if
  the providers behave differently.
- Move mids with small random steps around a shared underlying price, so LPs agree
  most of the time and occasionally don't (which is what produces locked and crossed
  books).
- Simulate last look from how far the market moved during the hold time, so rejects
  cluster when prices are moving fast, as they do in real markets.
