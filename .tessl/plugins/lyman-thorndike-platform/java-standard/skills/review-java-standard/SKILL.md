---
name: review-java-standard
description: Code Review lens for Java changes in a target repo. Reviews a pull request against the Java stack standard and for behaviour lost in migration from a Java EE legacy app (transactions, messaging, state, scheduling, configuration). Use as a lens in .tessl-code-review.yml scoped to Java sources, build files and Spring configuration.
---

# Review lens: Java stack standard

Review the change as a Java service in a target repo: code migrated from a Java EE legacy app into Spring Boot 4 on Java 21, to run as several replicas on Kubernetes. The rules are the [Java service standard](../java-service-standard/SKILL.md); what each legacy construct should have become is in its [legacy-to-target mapping](../java-service-standard/references/legacy-to-target.md). Read both before reviewing.

Report a finding when the change breaks a rule of the standard, or when it meets every rule and still loses something the application server used to do for the code. The second kind is this lens's main work: it is what the per-file verifiers and the other lenses cannot see.

## What the application server did silently

For each migrated class in the change, ask what the container supplied to the legacy version and check the change supplies it:

- **Transactions.** Session bean and MDB methods ran in a container-managed transaction. A migrated `@Service` or `@JmsListener` method that writes to the database needs `@Transactional` where the legacy boundary was. Look for calls between methods of the same class that rely on `@Transactional` (the proxy is bypassed), and for a transaction that used to span the database and a JMS send and is now two independent steps with no outbox, retry or idempotency.
- **Message redelivery.** An MDB that threw was redelivered. Check that a `@JmsListener` lets the exception propagate, or handles failure deliberately, and that a redelivered message does no harm.
- **Concurrency.** The container serialised access to stateful and singleton beans. A migrated singleton with mutable fields is now shared by every request thread.
- **Security.** `@RolesAllowed` and `web.xml` constraints removed with nothing in their place.

## More than one replica

The legacy app was one process. Flag anything in the change that is only correct with one:

- State kept in memory between requests: a field on a singleton, a static map, a session-scoped bean, `HttpSession` attributes.
- `@Scheduled` work that must happen once, with no lock and no CronJob.
- Generated identifiers or counters held in the JVM.
- Files written to local disk and read back later.
- In-process events or a local queue standing in for a broker topic other replicas need to hear.

## Health, shutdown and configuration

- A custom `HealthIndicator`, or a change to health group membership, that puts a database, broker or downstream call into **liveness**.
- Readiness that stays `UP` while a dependency the service cannot work without is down.
- Startup work that blocks for longer than the probes allow, or runs before readiness would report it.
- Listeners, executors or scheduled tasks that would be cut off on `SIGTERM` instead of finishing.
- A new setting that differs between environments and is given a literal value, a production-unsafe default, or is read with `System.getenv` in the middle of the code instead of bound through `@ConfigurationProperties`.
- A new dependency on a Spring Cloud discovery, config or gateway component where a Kubernetes Service name or a ConfigMap does the job.

## Behaviour carried over

- The change says it migrates a piece of the legacy app: is there a test that pins what that piece did? A migrated class with only a context-load test is a finding.
- Endpoints, message formats and database columns other systems rely on: unchanged, or the change is called out in the pull request.
- A test that swaps the production database engine or broker for an in-memory one.

## Stay silent on

- Rules the `java-standard` verifiers check file by file: forbidden imports, JNDI lookups, build file versions and packaging, hard-coded connection settings, logging calls, JUnit 4. Mention one only when it shows a wider problem.
- Kubernetes manifests, image signing, pipeline and policy: the platform standard's lens and checks own those.
- General correctness, security and style with no Java-standard angle: the default lenses own those.
- Code the change did not touch, unless the change makes it wrong.

Name the rule of the standard, or the container behaviour that was lost, in each finding, and say what the legacy code did where that is the evidence.
