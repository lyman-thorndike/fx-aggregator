# AGENTS.md

Guidance for coding agents and people working in `fx-aggregator`.

## What this is

The FX aggregator takes price streams from the desk's external liquidity providers (LPs),
combines them into one book per currency pair, and routes orders to the best available
prices. It also keeps a scorecard for each provider: how often its prices fill, how often
it rejects, and how long it holds an order before deciding.

This service is a demo. There are no real liquidity providers and no real orders.
Every flow is mocked inside the service: the providers, their price streams, last look,
fills and rejects. It doesn't call eBroker, `market-data`, `order-router` or any other
service. Nothing in its API or on screen says the data is mocked: like Trader UI, it
should look and behave like the real thing in a demo. Say so in code comments, tests and
tickets instead.

Work is tracked in the Jira project **FXA**. Each ticket says what is mocked and how.

The domain is explained in `.agents/skills/fx-aggregation/SKILL.md`. Read it before
working on pricing, the book, routing or scorecards.

## Stack

- Java 21, Spring Boot 4.2 and Gradle (Kotlin DSL, through the wrapper in `gradlew`).
  The build compiles with `--release 21` rather than a Gradle toolchain, so any JDK 21 or
  newer can run it. Don't add a toolchain block.
- `spring-boot-starter-webmvc` and `spring-boot-starter-actuator`. No database: all state
  is in memory.
- Prices reach clients as a JSON API plus a server-sent events (SSE) stream.
- The deployable artifact is a GraalVM native image in a distroless container. Native
  start-up is what makes scale-to-zero hosting usable, so keep the build native-friendly:
  no runtime classpath scanning tricks, reflection only where Spring's AOT processing
  covers it, and no libraries that don't support native images.

## Development environment

No JDK is installed system-wide, on purpose. The JDK comes from the Nix dev shell in
`flake.nix`, which direnv loads through `.envrc` when you enter the directory (run
`direnv allow` once). Without direnv, prefix commands with `nix develop -c`.
Don't install a JDK any other way, and don't let Gradle download toolchains.

## Commands

| Command | What it does |
|---|---|
| `./gradlew build` | Compile, run every test and build the jar. Must pass before you open a PR. |
| `./gradlew bootRun` | Run the service locally on port 8080, or on `$PORT` if set |
| `./gradlew nativeCompile` | Build the native executable (needs GraalVM 25; normally done in the container build) |
| `docker build -f Containerfile --platform linux/amd64 .` | Build the deployable image. Slow; CI only does it on `main`, so run it before pushing native-sensitive changes. |

When you add a command, add it to this table in the same PR.

## Container

`Containerfile` builds the image in two stages: GraalVM 25 (its `-muslib` image) compiles a
fully static executable linked against musl, and only that executable is copied into a
distroless `static-debian13` image that runs as a non-root user. The final image has no
C library, OpenSSL or shell, which is why its vulnerability scan is clean; keep it that
way. Don't add dependencies that need glibc or other native libraries at runtime.
Base images are pinned by digest; update the digest, not just the tag.
Cloud Run runs `linux/amd64`, so build for that platform. On an ARM Mac, build in an ARM
VM that runs amd64 through Rosetta (Colima with `vmType: vz` and `rosetta: true`); it takes
about four minutes. Full x86 emulation under QEMU crashes the JVM.

## Pipeline

`ci.yml` runs on every pull request and push to `main`. On a pull request it runs
`./gradlew build` and nothing else, in under a minute. On `main`, once that passes, it
builds the native image (about five minutes). The image is temporary: it goes to ttl.sh
under a random name with a one-hour expiry, and separate jobs pull it by digest to scan
it (failing on critical findings) and to start it and check its health. Publish runs only
after all of that passes, so a change that breaks the native build stops on `main` and
never ships; build the image locally first if a change touches reflection, resources or
native configuration. Use
ttl.sh for any temporary image in CI or CD, always pulled by digest; it never reaches
Artifact Registry or Cloud Run. A new push to a pull request cancels its older runs.

`infra.yml` plans `infra/` on pull requests that change it (the plan goes in a comment)
and applies it on `main`, through Keycard with no Google key. See `infra/README.md`.

Pin every action to a full commit SHA, with its version in a comment
(`uses: actions/checkout@<sha> # v4.4.0`). Dependabot keeps the pins current, along with
the Gradle plugins and the `Containerfile`'s base image digests.

## Hosting

The service runs on Google Cloud Run, sized and configured to stay inside the free tier.
These settings are requirements, not suggestions:

- Minimum instances 0. The service scales to zero when nobody is using it.
- CPU is allocated only while a request is being served. Don't rely on background
  threads doing work between requests: they are frozen while the instance is idle.
- One small instance size (1 vCPU, 512 MiB or less). Don't raise it to fix a
  performance problem without a ticket that says so.
- No load balancer, no database, no other paid Google services.

The service is Terraform in `infra/`, in the `lyman-thorndike` project (`us-west1`). Change
hosting there, not in the Cloud Console. Its accounts, the Keycard trust and the image
repository belong to the platform team, in `lyman-thorndike/gcp-foundation`.

## Rules

### Mocked flows
- Make no outbound network calls, with one exception (below). No HTTP clients, sockets or
  SDKs that reach anything else outside the process. Every market flow is mocked inside
  the service.
- Keep the mock providers and their behaviour in the `com.lymanthorndike.fxaggregator.mock`
  package, behind interfaces the rest of the service uses (for example
  `LiquidityProvider`). Aggregation, routing and scorecards must not know they're
  talking to mocks, so a real feed could replace one later.
- Compute mock prices from the clock and a fixed seed when they're asked for, not from a
  background thread that ticks. The instance may have been idle, or just started, and the
  prices must still be right and continuous.
- Start from the same state every time: the same providers, pairs and seed. A restart
  shouldn't change what a demo shows.
- Every SSE stream ends after at most 15 minutes, and the client reconnects. A forgotten
  browser tab must not keep an instance billed all day.

### Feature flags (the one exception)
The service evaluates feature flags with LaunchDarkly's server-side Java SDK, for a
LaunchDarkly demo. It may reach exactly these, and nothing else:

- **LaunchDarkly**, through its SDK only, with its default endpoints.
- **Cloud Run's metadata server** (`metadata.google.internal`), for a Google ID token for
  the service's own account, addressed to Keycard's markets zone.
- **Keycard's markets zone token endpoint**, to exchange that ID token for the
  LaunchDarkly SDK key (application FX Aggregator Runtime, resource
  `urn:lyman-thorndike:markets:resource:launchdarkly:fx-aggregator`, in
  `lyman-thorndike/keycard`, `fx_aggregator_runtime.tf`).

Rules for it:
- Fetch the key once at start-up. Never log it, put it in an error, or expose it in an
  endpoint.
- Off Cloud Run (no metadata server), use `LAUNCHDARKLY_SDK_KEY` if it's set, otherwise
  run the SDK offline so every flag takes its default. Tests always run offline.
- Wait for the SDK to initialise for a few seconds at most, then serve with defaults.
  A flag that can't be evaluated must leave the service working, with the default
  being the behaviour before the flag existed.
- Keep flag evaluation behind an interface, so aggregation, routing and scorecards
  don't depend on LaunchDarkly's types.
- The SDK's streaming connection only gets updates while the instance has CPU, which
  is while a request (such as a price stream) is open. That's fine for a demo: warm the
  service with a request first.

### Data that looks real
- Use real currency pairs (EUR/USD, USD/JPY, GBP/USD, AUD/USD, USD/CHF, USD/CAD,
  EUR/GBP and so on) at believable price levels.
- Quote prices to the pair's convention: 5 decimal places for most pairs, 3 for JPY
  pairs. Spreads and sizes should be what a major-pair desk would expect.
- Provider names are fictional. Never use the name of a real bank, ECN or trading
  platform.
- References look like production ones, for example `FXA-ORD-000123`. Never use
  `SIM`, `TEST`, `MOCK`, `DEMO` or placeholder text in anything a client of the API sees.

### Code and tests
- Keep domain logic in plain Java classes with no Spring dependency, and unit-test them:
  book building, best-price selection, order splitting, scorecard maths.
- Name packages after domain concepts (`book`, `routing`, `scorecard`, `mock`), not
  after layers.
- Use `BigDecimal` for prices and amounts. Never use `double` for money.
- Tests that depend on time use an injected `Clock`, never the system clock.

## Pull requests

- One FXA ticket per pull request. Start the title with the ticket key, for example
  `FXA-1: Stream prices from mock liquidity providers`.
- Keep pull requests small enough to review in one sitting. If a ticket grows, split it.
- Describe what changed and how it was tested. For API changes, include an example
  request and response.
- CI and review must pass before merge, but don't wait for them. Run the build and tests
  locally before you push, open the pull request, and stop. CI takes about eight minutes,
  most of it the native image, and the shepherd deals with failed checks and Tessl
  Reviewer's findings after the pull request is open. A pending or failing remote check,
  or a review that asks for changes, doesn't make an implement run a failure.
- Don't merge your own pull request.

## Skills

Agent skills live in `.agents/skills/`. Start with `fx-aggregation`.

# Agent Rules <!-- tessl-managed -->

@.tessl/RULES.md follow the [instructions](.tessl/RULES.md)
