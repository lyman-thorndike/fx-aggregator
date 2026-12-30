# FX Aggregator

FX liquidity aggregation for the Lyman, Thorndike & Co. desks: price streams from the desk's
liquidity providers, combined into one book per currency pair, with best-price routing and
a scorecard for each provider.

**Try it: [fxagg.lymanthorndike.co/api/providers](https://fxagg.lymanthorndike.co/api/providers)**

The service scales to zero, so the first request after a quiet spell takes a moment to wake it.

## This is a demo

FX Aggregator is a demonstration service. Nothing in it trades.

- **Lyman, Thorndike & Co. is a fictional firm.** It has no desks, no clients and no
  liquidity providers.
- **The providers are made up.** Halvorsen Bank, Meridian Securities, Castellan Markets,
  Northgate Liquidity and Ashby & Rowe don't exist, and the names don't belong to any real
  bank, ECN or trading platform.
- **None of the prices are real.** The currency pairs are real and the prices sit at
  believable levels, quoted to each pair's convention, but every price is computed inside
  the service from the clock and a fixed seed. They aren't market data.
- **Nothing is routed anywhere.** Orders, last look, fills and rejects all happen inside the
  service. It doesn't call any other system.
- **The one outside connection is LaunchDarkly,** for feature flags (see below). The SDK key
  comes from Keycard at start-up, never from a file or an environment variable on Cloud
  Run.

The API itself never says any of this. That's deliberate: in a demo it should look and
behave like a real aggregator, so the rule in [`AGENTS.md`](AGENTS.md) is that nothing a
client sees labels data as mock. This README is where it's said instead.

## What the demo is for

FX Aggregator exists to show two things.

1. **A Java service built ticket by ticket through the Tessl factory.** Like
   [Trader UI](https://github.com/lyman-thorndike/trader-ui), every feature starts as a
   Jira ticket, and a coding agent takes it to a reviewed pull request. This repo is the
   backend version of that story: Spring Boot, a native image, Cloud Run, and the
   platform team's Java standard enforced by verifiers on every pull request.
2. **Feature flags with LaunchDarkly, and what changes when an agent knows about them.**
   The service evaluates flags with LaunchDarkly's server-side SDK, so a flag can change
   which providers are in the book, or how orders are routed, while prices are streaming.
   The larger demo builds the same change twice: once with today's factory, and once with
   LaunchDarkly's agent skills and Tessl verifiers in the loop, so the agent decides what
   belongs behind a flag and the verifiers check that it was flagged properly. The two pull
   requests show what bringing release safety into the agent's context changes about what
   gets built.

Because the service is deterministic (same providers, same seed, prices from the clock), a
demo shows the same thing every time, and a restart doesn't change it.

## The plan

The service is built in seven tickets. Each one builds on those before it, and the board in
Jira says where each stands.

| Ticket | What it adds |
|---|---|
| FXA-1 | Mock liquidity providers, their quotes and ladders |
| FXA-2 | The aggregated book for each pair |
| FXA-3 | A live price stream (server-sent events, 15 minutes per connection) |
| FXA-4 | The book view |
| FXA-5 | Feature flags through LaunchDarkly |
| FXA-6 | Orders and last look |
| FXA-7 | Provider scorecards |

The API so far:

| Request | Returns |
|---|---|
| `GET /api/providers` | The providers, their type, pairs and execution style |
| `GET /api/providers/{id}/quotes/{pair}` | One provider's current quote ladder for a pair |
| `GET /livez`, `GET /readyz` | Liveness and readiness |

## How it gets built

A software factory is a pipeline where coding agents take well-written tickets through to
reviewed pull requests, while people decide what gets built and what gets merged.

```mermaid
flowchart LR
    A[Jira ticket in FXA] -->|assigned to Tessl| B[Tessl factory]
    B -->|opens| C[Pull request]
    C --> D[CI: build, image, scan, smoke test]
    C --> E[Tessl Reviewer and Tessl Verify]
    E -->|comments| B
    C -->|a person merges| F[main]
    F --> G[publish and deploy to Cloud Run]
```

1. **Someone writes a ticket.** Work starts as a ticket in the Jira project **FXA**, with
   why it matters, what's in and out of scope, and numbered acceptance criteria. Tickets
   that build on each other are joined with Jira "blocks" links.
2. **Assigning it to Tessl hands it to the factory.** If a ticket's blockers are still
   open, the factory says so on the ticket and waits; when the last blocker is done, it
   picks the ticket up again by itself. Otherwise it works on a branch named
   `tessl/jira-…` and opens a pull request titled with the ticket key. The ticket moves
   across the board as it goes: In Progress when work starts, In Review when the pull
   request opens, Done when it merges.
3. **The agent works from the repo's own context.**
   - [`AGENTS.md`](AGENTS.md): what the service is, the stack, hosting limits, and the rules
     for mocked flows, feature flags, realistic data, code and pull requests.
   - [`.agents/skills/fx-aggregation/`](.agents/skills/fx-aggregation/SKILL.md): how FX
     liquidity aggregation works and the terms the desk uses.
   - [`tessl.json`](tessl.json): the Tessl manifest. It installs the platform team's Java
     standard, the design system, the compliance team's engineering controls and the
     factory itself, declares the verifiers, and defines the factory's loops.
4. **Each pull request is checked several ways.**
   - **CI** (`.github/workflows/ci.yml`) runs `./gradlew build`, builds the native image,
     scans it for vulnerabilities, and starts it to check its health. The image is
     temporary and never reaches production.
   - **Tessl Reviewer** reviews the change through the lenses in
     [`.tessl-code-review.yml`](.tessl-code-review.yml), including the Java standard's own
     review lens. The factory answers its comments and pushes fixes to the same pull
     request.
   - **Tessl Verify** runs the verifiers declared in `tessl.json`: the Java standard's
     checks on source, build files, configuration and tests, and the design system's
     checks on anything served to a browser.
5. **A person reviews and merges.** Nobody merges their own pull request. A merge to `main`
   publishes a signed image and deploys it to Cloud Run, through Keycard, with no
   long-lived Google key anywhere.

## Order clients

`GET /api/clients` lists the fictional clients configured in `application.properties`.
`GET /api/clients/{id}` returns one client or 404. Select a client in the book header
before placing an order. The browser remembers the ID across reloads.

`POST /api/orders` now requires `clientId` instead of a free-text `client`, for example
`{"pair":"EUR/USD","side":"BUY","amount":1000000,"clientId":"FXA-CLI-000001"}`.
Missing or unknown IDs return 400 with a `detail` message. The order response and
`GET /api/orders/{id}` include the selected `client` with its ID, name, type and tier.

## Limit orders

For a market order, omit both `limitPrice` and `timeInForce`. `POST /api/orders`
returns HTTP 400 if you supply `timeInForce` without a limit price. With a limit,
`timeInForce` is `IOC` (the default) or `FOK`. For example:

```json
{"pair":"EUR/USD","side":"BUY","amount":5000000,"clientId":"FXA-CLI-000001","limitPrice":1.08530,"timeInForce":"FOK"}
```

Buys take asks at or below the limit. Sells take bids at or above it. The
router checks each refreshed book, including after a rejection. A buy more
than 100 pips below the best ask or a sell more than 100 pips above the best
bid returns HTTP 400. Prices must be positive and fit the pair's precision.

IOC keeps fills and cancels the remainder. FOK sends no request if the initial
eligible depth cannot cover the order. It checks depth again before each retry.
Provider decisions in this service are provisional for FOK: if the route cannot
finish, no fills are committed. An accepted request then has a null `fillPrice`
and `slippage`. A real provider would need to support conditional execution.

Limit orders report `cancelledAmount` and `unfilledReason` (insufficient liquidity,
last-look rejection or routing limit). Fully cancelled orders have status
`CANCELLED`; partially filled IOC orders have status `PARTIALLY_FILLED`.

## Routing limits

`POST /api/orders` accepts up to eight concurrent routes per instance. Additional
submissions return HTTP 503 without entering the book or waiting for a slot.
The book refreshes between attempts. A route stops after 36 consecutive rejections
or 50 total attempts. At the longest configured hold of 80 ms, that allows at most
four seconds of provider holds. If a limit stops an unfinished order, the
response and history show `routingLimitReached: true`. Fills still count toward the
filled amount and VWAP. A partial fill from running out of quotes reports `false`.

## Provider scorecards

`POST /api/orders/batch` with JSON `{"count":500}` submits 1 to 500 market orders
across pairs, sizes and sides. It reserves up to seven of the eight route slots
or returns 503. Keep the request open: orders count as they finish, and the
response is 201 with the submitted count when the batch ends.

`GET /api/scorecards` lists every provider. `GET /api/scorecards/meridian` returns
one card with `overall` and `pairs` (keyed by symbol, for example `USD/JPY`).
These figures accumulate in memory since start, independent of order history.

- Each provider attempt counts once, including retries. Hold times include
  rejects. P95 is the nearest rank. Slippage averages the cost of fills against
  the original shown price for that slice, in pips. Positive means more costly.
- Markouts compare the tradeable mid at each fill with the mid 1, 5 and 30 seconds
  later. A rise benefits a buy and a fall benefits a sell. Negative is adverse.
  Each mean includes only observations available at that horizon.
- The service estimates top-of-book share from up to 128 evenly spaced samples
  per pair since startup. The interval starts at 100 ms and doubles whenever
  the history would exceed that limit. Order completions and reads reconstruct
  the same startup-based timeline regardless of request frequency.
  Each provider matching either best tradeable price counts once per
  sample, including ties. Shares need not sum to 100%.
- Attempt and fill counts start at zero. Percentages, averages and percentiles
  are `null` until they have observations.

## Run it locally

No JDK is installed system-wide. The JDK comes from the Nix dev shell in `flake.nix`, which
direnv loads when you enter the directory (run `direnv allow` once; without direnv, prefix
commands with `nix develop -c`).

```sh
./gradlew build     # compile, test and build the jar
./gradlew bootRun   # run on port 8080, or on $PORT
```

Locally there's no metadata server, so flags come from `LAUNCHDARKLY_SDK_KEY` if it's set,
and otherwise every flag takes its default.

## Where things are

| Path | What's there |
|---|---|
| `src/main/java/.../provider/` | Liquidity providers, quotes and ladders, and the providers API |
| `src/main/java/.../mock/` | The mock providers and the market model that prices them |
| `src/main/java/.../pair/` | Currency pairs and their quoting conventions |
| `src/main/resources/` | Configuration |
| `infra/` | The Cloud Run service and its `fxagg.lymanthorndike.co` hostname, in Terraform (see [`infra/README.md`](infra/README.md)) |
| `Containerfile` | The native image, built on GraalVM and run on distroless |
| `.agents/skills/` | Agent skills, including links to the vendored Tessl plugins |
| `.tessl/plugins/` | Vendored Tessl plugins and their verifiers |

## Contributing

Read [`AGENTS.md`](AGENTS.md) first. It's written for people and agents alike, and it's the
source of truth for how this repo works. One FXA ticket per pull request, with the ticket
key at the start of the title.

Owner: Sam Whitaker
