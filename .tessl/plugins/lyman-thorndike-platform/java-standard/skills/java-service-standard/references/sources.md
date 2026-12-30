# Sources

Versions were checked on 2026-11-16: Spring Boot 4.1.2 was current, requiring Java 17 or later, Spring Framework 7.0.10 or later, Maven 3.6.3 or later, Gradle 8.14 or later or 9.x, and a Servlet 6.1 container (Tomcat 11, Jetty 12.1). The firm sets Java 21 above Spring Boot's own minimum.

## Spring Boot

- System requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Spring Boot 4.0 migration guide (Jakarta EE 11 and Servlet 6.1 baseline, modular starters such as `spring-boot-starter-webmvc`, probes enabled by default, Undertow and executable-jar launch scripts removed, Jackson 3): https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide
- Actuator endpoints, including Kubernetes probes and the warning against external checks in liveness: https://docs.spring.io/spring-boot/reference/actuator/endpoints.html#actuator.endpoints.kubernetes-probes
- Kubernetes probes on the main port (`management.endpoint.health.probes.add-additional-paths` serves the liveness group at `/livez` and readiness at `/readyz`): https://docs.spring.io/spring-boot/reference/actuator/endpoints.html
- Graceful shutdown: https://docs.spring.io/spring-boot/reference/web/graceful-shutdown.html
- Externalised configuration, including config trees for mounted ConfigMaps and Secrets: https://docs.spring.io/spring-boot/reference/features/external-config.html
- Structured logging: https://docs.spring.io/spring-boot/reference/features/logging.html#features.logging.structured
- Container images from a Dockerfile, including layered jars: https://docs.spring.io/spring-boot/reference/packaging/container-images/dockerfiles.html
- Deploying to Kubernetes (container lifecycle, probes): https://docs.spring.io/spring-boot/how-to/deployment/cloud.html#howto.deployment.cloud.kubernetes
- Testcontainers and `@ServiceConnection`: https://docs.spring.io/spring-boot/reference/testing/testcontainers.html
- JMS: https://docs.spring.io/spring-boot/reference/messaging/jms.html
- SQL databases and JPA: https://docs.spring.io/spring-boot/reference/data/sql.html

## Images

- Distroless Java images: https://github.com/GoogleContainerTools/distroless/tree/main/java

## Java EE and Jakarta EE migration

- Jakarta EE 9 namespace change (`javax.*` to `jakarta.*`): https://jakarta.ee/blogs/javax-jakartaee-namespace-ecosystem-progress/
- Jakarta EE 11 platform: https://jakarta.ee/specifications/platform/11/
- Red Hat Migration Toolkit for Applications: https://docs.redhat.com/en/documentation/migration_toolkit_for_applications
- Konveyor rulesets (the open-source rules behind it): https://github.com/konveyor/rulesets
- OpenRewrite, Jakarta EE migration recipe: https://docs.openrewrite.org/recipes/java/migrate/jakarta/javaxmigrationtojakarta
- OpenRewrite, Spring Boot migration recipes: https://docs.openrewrite.org/recipes/java/spring/boot4

## The first legacy app

- IBM DayTrader 7 (Java EE 7 on WebSphere Liberty): https://github.com/WASdev/sample.daytrader7

## Kubernetes in place of Spring Cloud

- Spring Cloud Kubernetes reference, on native service discovery through Kubernetes Services and DNS: https://docs.spring.io/spring-cloud-kubernetes/reference/
- Kubernetes DNS for Services and Pods: https://kubernetes.io/docs/concepts/services-networking/dns-pod-service/
