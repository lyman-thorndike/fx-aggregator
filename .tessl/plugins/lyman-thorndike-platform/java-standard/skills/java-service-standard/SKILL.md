---
name: java-service-standard
description: The Java stack standard, the rules a Java service in a target repo meets on top of the platform standard (Spring Boot 4 on Java 21, runnable jar, Actuator health at /livez and /readyz, externalised config, a root Containerfile on a distroless JRE, JSON logs, JUnit and Testcontainers). Use when writing, migrating or reviewing Java code or build files in a target repo, when assessing a Java legacy app for findings, or when mapping Java EE code (EJB, MDB/JMS, JPA, JSF/JSP, JNDI, Liberty server.xml) to its Spring Boot replacement.
---

# Java service standard

The Java stack standard: what every Java service in a target repo meets, on top of the platform standard, `lyman-thorndike-platform/platform-standard`. The platform standard owns everything outside the JVM and its build: the shape every service shares (root `Containerfile`, `deploy/`, port 8080, the probe paths), Kubernetes manifests, probe and resource settings on the Deployment, image pinning and signing, Kyverno policies, the pipeline. This standard owns what the service is built from and how it behaves so that those platform rules can be met. Where the two meet, read the platform standard's rule and follow it.

A service meets the standard when every rule below holds. A rule that does not hold is a finding against the target repo, naming the rule by its heading.

When the code being written replaces Java EE code from a legacy repo, read [references/legacy-to-target.md](references/legacy-to-target.md) for what each legacy construct becomes.

## Runtime and framework

- **Spring Boot 4.x**, on the current 4.x line (4.1 when this was written). 4.0 is the floor.
- **Java 21**, set as the toolchain or `java.version` in the build and used by the image. Spring Boot 4 itself accepts Java 17; the firm's baseline is 21.
- **Jakarta EE 11 namespace**: `jakarta.*` imports throughout. A `javax.persistence`, `javax.servlet`, `javax.jms`, `javax.inject`, `javax.annotation`, `javax.validation`, `javax.transaction` or `javax.ws.rs` import is unmigrated code. (`javax.sql`, `javax.crypto`, `javax.net` and the rest of Java SE keep their names.)
- **Spring Boot manages dependency versions.** Use its parent POM, BOM or Gradle plugin and leave managed dependencies without a version.
- **Plain Spring Boot, without Spring Cloud infrastructure.** Kubernetes provides it: a Service's DNS name replaces Eureka and client-side discovery, ConfigMaps and Secrets replace Config Server, the platform's ingress replaces a gateway the service would run itself. Call another service at its Kubernetes Service name, taken from configuration.

## Build

- **Maven or Gradle, with the wrapper committed** (`mvnw` and `.mvn/wrapper/`, or `gradlew` and `gradle/wrapper/`). The pipeline and every agent build through the wrapper.
- **One runnable jar per service**, produced by the Spring Boot plugin (`spring-boot-maven-plugin` repackage, or `bootJar`) and started with `java -jar`. Packaging is `jar`.
- **The service carries its own server.** Embedded Tomcat or Jetty, from the starters. The build has no EAR or WAR module, no `ejb` packaging, no application-server plugin (`liberty-maven-plugin`, `wildfly-maven-plugin`, `cargo`), and no dependency on an application-server API (`javaee-api`, `jakarta.jakartaee-api`, `com.ibm.websphere.*`, `org.jboss.*` server modules).
- **The repository holds no application-server configuration**: `server.xml`, `ibm-web-bnd.xml`, `ejb-jar.xml`, `application.xml`, `jboss-web.xml`, `persistence.xml` naming a JTA data source.

## Health and lifecycle

- **Actuator is on the classpath** (`spring-boot-starter-actuator`) of every service.
- **Liveness at `/livez` and readiness at `/readyz`, on the service port**: the paths `lyman-thorndike-platform/platform-standard` gives every service. Actuator serves them on the main port with the probe groups and their additional paths turned on:

  ```yaml
  management:
    endpoint:
      health:
        probes:
          enabled: true
          add-additional-paths: true
  ```

  `probes.enabled: true` keeps the `liveness` and `readiness` groups on outside Kubernetes too (in tests and local runs), and `add-additional-paths` serves them at `/livez` and `/readyz` on `server.port` (8080). Leave `management.server.port` at its default and keep the Actuator base path at `/actuator`.
- **Liveness reports only the process's own state.** A database, broker or downstream service belongs in readiness: `management.endpoint.health.group.readiness.include: readinessState,db`. A liveness check on an external system makes Kubernetes restart every replica when that system fails.
- **Only `health` is exposed over HTTP** unless a ticket asks for more; `info` and `prometheus` are the usual additions, served under `/actuator`. `management.endpoints.web.exposure.include=*` fails the standard.
- **Shutdown is graceful.** Leave `server.shutdown` at its default (`graceful`) and keep `spring.lifecycle.timeout-per-shutdown-phase` shorter than the pod's termination grace period, so in-flight requests and message listeners finish on `SIGTERM`.
- **State lives outside the process**: in the database, the broker or a cache service. Any replica can serve any request, so HTTP session state, stateful beans held in memory between requests, and files written to the container's filesystem all move out.

## Configuration

- **Everything that differs between environments comes from the environment**: environment variables, or ConfigMap and Secret files mounted and read with `spring.config.import=optional:configtree:/path/`. That covers JDBC URLs, broker URLs, hostnames of other services, credentials, and feature switches.
- **`application.yaml` in the jar holds defaults that are true everywhere**, and placeholders for the rest: `spring.datasource.url: ${DATABASE_URL}`. A placeholder may carry a default only when the default is safe in production. Values for a developer's machine go in a `local` profile or come from Testcontainers.
- **Credentials appear in no committed file**, in any profile, including test fixtures that reach real systems.
- **Bind configuration with `@ConfigurationProperties`** records, validated at startup, so a missing value stops the service before it takes traffic.
- **Dependencies are injected by constructor.** Code never looks anything up by name: no `InitialContext`, no `java:comp/env`, no `@Resource(lookup = ...)`.

## Data

- **An external database**, reached through a `DataSource` Spring Boot configures from `spring.datasource.*`. Embedded databases (Derby, H2, HSQLDB) are for nothing but a `local` profile; tests use Testcontainers.
- **Spring Data JPA or `JdbcClient`** for access; transactions with `@Transactional` on the service layer.
- **Schema changes are versioned migrations** (Flyway or Liquibase) that run before the new code takes traffic. `spring.jpa.hibernate.ddl-auto` is `validate` or `none`.

## Container image

- **A `Containerfile` at the repo root, with two stages**, the image build `lyman-thorndike-platform/platform-standard` gives every service and the one its deploy check runs. The build stage is a JDK 21 image that builds the jar through the wrapper. The final stage is a distroless Java 21 runtime (`gcr.io/distroless/java21-debian13`) holding the jar and nothing else: no JDK, build tool or application server.
- **Starts as `ENTRYPOINT ["java", "-jar", "/app/app.jar"]`**, so the JVM is PID 1 and receives `SIGTERM`.
- **The `Containerfile` is the only image build.** Remove Jib and `spring-boot:build-image` or `bootBuildImage` configuration where a build file has it: an image the deploy check did not build is not the image the cluster admits.
- **Listens on 8080**, Spring Boot's default.
- **Writes only under `/tmp`** (embedded Tomcat's work directory), so the pod runs with a read-only root filesystem and an `emptyDir` mounted there.
- **The JVM sizes its heap from the container's memory limit.** Tune it with `-XX:MaxRAMPercentage` in `JAVA_TOOL_OPTIONS` on the Deployment; the image carries no `-Xmx`.

Digest pins, the numeric non-root `USER`, signing, registries and admission are the platform standard's rules.

## Logging

- **To stdout only**, as the platform standard requires. No file appender, no `logging.file.*`, no log directory in the image.
- **Structured**: `logging.structured.format.console` set to `ecs` or `logstash`, one JSON event per line.
- **Through SLF4J.** `System.out`, `System.err`, `printStackTrace()` and `java.util.logging` calls in service code are replaced with a logger.
- Log an exception once, where it is handled, with the exception object as the last argument.

## Tests

- **JUnit Jupiter**, the version Spring Boot manages. Tests are written for the target; JUnit 4 (`org.junit.Test`, `@RunWith`, `@Rule`) and Arquillian stay in the legacy repo.
- **Layer tests for a layer, `@SpringBootTest` for the service**: `@WebMvcTest`, `@DataJpaTest`, and one context-load test at least. (Spring calls these slice tests; here a **slice** is a piece of migrated behaviour.)
- **Testcontainers for anything the service talks to**: the same database engine and broker it uses in production, wired with `@ServiceConnection`. An in-memory substitute for a different engine proves little.
- **Migrated behaviour has a test that pins it** before the legacy code it came from is considered replaced: the test states what the legacy app did, and passes on the target.
- `./mvnw verify` or `./gradlew build` runs all of it, with only a container runtime as a prerequisite.

## Checks

The file-level rules above are also `tessl change verify` verifiers, in [verifiers/](verifiers/) beside this file, grouped by what they read: `source/` (Java under `src/main`), `build-files/` (POMs and Gradle files), `config/` (Spring `application*` YAML and properties files), `test/` (Java under `src/test`). In a target repo that has them registered, run `tessl change verify` before pushing and fix what it reports.

## Sources

Where each rule comes from, and the versions checked: [references/sources.md](references/sources.md).
