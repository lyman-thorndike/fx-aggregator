# Legacy-to-target mapping

What each Java EE construct in a legacy repo becomes in a target repo that meets the [Java service standard](../SKILL.md). Written with a Java EE 7 app on WebSphere Liberty in mind (IBM DayTrader 7, the estate's `ebroker`: EJB, MDB over JMS, JSF and JSP, JPA, embedded Derby), and true of Java EE apps generally.

Use it in both directions: during assessment, each left-hand construct found in a legacy app is a candidate finding; during implementation, the right-hand column is what to write. Migrated code reaches a target repo only as **slices**: one piece of the legacy app's behaviour, written natively on Spring Boot with the legacy code as reference, never copied across and converted.

## Components

| Legacy | Target | Watch for |
| --- | --- | --- |
| `@Stateless` session bean | A `@Service` bean, constructor-injected | Container-managed transactions were implicit (`REQUIRED` on every business method). Put `@Transactional` on the class or method to keep them. |
| `@Stateful` session bean | A stateless `@Service` plus state held outside the process (database row, cache service, or state passed by the client) | Conversational state in memory breaks with more than one replica. `@SessionScope` beans carry the same problem. |
| `@Singleton` / `@Startup` | A singleton `@Component` (the Spring default); startup work in an `ApplicationRunner` | `@Lock` and container-managed concurrency are gone: use ordinary Java concurrency, and remember each replica has its own instance. |
| `@Local` / `@Remote` interfaces, remote EJB calls (RMI/IIOP) | In-process: inject the bean. Across services: an HTTP API called with `RestClient` or an HTTP interface client | Remote interfaces often mark a seam. Calls that were one transaction become two; decide what happens when the second fails. |
| `@EJB`, `@Inject`, `@Resource` injection | Constructor injection | `@Inject` still works with Spring, but the estate uses constructors. |
| `@Asynchronous`, `ManagedExecutorService` | `@Async` with a configured `TaskExecutor`, or virtual threads (`spring.threads.virtual.enabled=true`) | |
| EJB timers (`@Schedule`, `TimerService`) | `@Scheduled` | Every replica fires. Use a Kubernetes CronJob, or a lock (ShedLock), when the job must run once. |
| Interceptors (`@AroundInvoke`) | Spring AOP `@Aspect`, or a `HandlerInterceptor` for web concerns | |
| `ejb-jar.xml`, EAR `application.xml` | Deleted. Each service is its own jar | One EAR with several modules usually becomes several services, or one service with packages. |

## Messaging

| Legacy | Target | Watch for |
| --- | --- | --- |
| Message-driven bean (`@MessageDriven`, `onMessage`) | A method annotated `@JmsListener` on a Spring bean (`spring-boot-starter-jms` plus a broker starter such as `spring-boot-starter-artemis`) | MDB transactions were container-managed and often XA with the database. See distributed transactions below. |
| `JMSContext` / `ConnectionFactory` and `Queue` from JNDI | `JmsClient` or `JmsTemplate`, with destination names from configuration | |
| The application server's embedded messaging engine | An external broker, run by the platform | The broker is no longer in the app's process. Its URL and credentials are configuration. |
| Topic used to fan out to in-process listeners | `ApplicationEventPublisher` if publisher and listeners stay in one service; the broker if they do not | |
| Moving off JMS altogether (Kafka, NATS) | Spring for Apache Kafka, or the estate's client | A redesign, not a mapping: ordering, redelivery and transactions all differ. Needs its own ticket. |

## Persistence

| Legacy | Target | Watch for |
| --- | --- | --- |
| `persistence.xml` with a `jta-data-source` | Deleted. `spring.datasource.*` and `spring.jpa.*` properties; entities found by scanning | Vendor properties in `persistence.xml` (OpenJPA, EclipseLink) have no Hibernate equivalent by default. Check fetch and flush behaviour with tests. |
| `@PersistenceContext EntityManager` in DAOs and session beans | Spring Data JPA repositories; keep an injected `EntityManager` only for queries a repository cannot express | |
| `javax.persistence.*` | `jakarta.persistence.*` | Part of the namespace move; OpenRewrite automates it. |
| Named queries, JPQL | Kept, or moved to repository `@Query` methods | Provider-specific JPQL extensions need rewriting for Hibernate. |
| Direct JDBC through a JNDI `DataSource` | `JdbcClient` with the auto-configured `DataSource` | |
| Embedded Derby or other in-process database | An external database, with its schema under Flyway or Liquibase | Derby SQL and types need translating. Data migration is its own piece of net-new work. |
| JTA / XA transactions across database and JMS | A local transaction per resource, with an outbox table or idempotent listeners | Spring Boot ships no XA transaction manager. Treat every XA use as a design decision and record it. |
| Table or key generators (`@TableGenerator`, a keygen EJB) | Database sequences or identity columns | Existing key ranges must be preserved when data moves. |

## Web

| Legacy | Target | Watch for |
| --- | --- | --- |
| JSF pages and managed beans (`@ManagedBean`, `@Named` with `@SessionScoped`) | Either Thymeleaf templates with Spring MVC controllers, for a server-rendered UI that stays with the service; or a REST API, with the UI as a separate front-end in its own target repo | Pick per service and record it. JSF view state and session-scoped beans do not carry over: model the state explicitly. |
| JSP, JSTL, servlets that forward to JSPs | The same two options. JSPs do not work in a runnable jar | |
| `HttpServlet` subclasses | `@RestController` or `@Controller` methods | |
| Servlet filters, listeners in `web.xml` | `Filter` beans, `HandlerInterceptor`, or Spring Security; `web.xml` deleted | |
| JAX-RS resources (`@Path`, `@GET`) | Spring MVC (`@RestController`, `@GetMapping`) | Keep paths and payloads identical when other systems call them. |
| JAX-WS / SOAP endpoints | Spring Web Services if the contract must stay; otherwise REST with the consumers migrated | |
| WebSocket endpoints (`@ServerEndpoint`) | Spring WebSocket handlers | Connections stick to one replica; broadcast through the broker. |
| `HttpSession` state | Stateless requests; where a session is unavoidable, Spring Session backed by an external store | |
| Container security (`<security-constraint>`, `@RolesAllowed`, a Liberty user registry) | Spring Security, with identity from the firm's provider | The platform standard and security controls decide the mechanism. |

## Lookups and server configuration

| Legacy | Target |
| --- | --- |
| `new InitialContext().lookup("java:comp/env/...")`, `@Resource(lookup = ...)`, `@Resource(name = ...)` | Constructor injection of the bean, or a `@ConfigurationProperties` value for a plain setting |
| `<env-entry>` in `web.xml`, `<jndiEntry>` in `server.xml` | A property in `application.yaml`, set per environment from a ConfigMap or Secret |

Liberty's `server.xml` is the list of what the server did for the app. Each entry becomes a starter, a property, or a platform concern:

| `server.xml` | Target |
| --- | --- |
| `<featureManager>` features: `servlet`, `jsp`, `jsf` | `spring-boot-starter-webmvc` (and `spring-boot-starter-thymeleaf`) |
| `jaxrs`, `jsonp`, `jsonb` | `spring-boot-starter-webmvc` with Jackson |
| `ejbLite`, `ejb`, `mdb`, `cdi` | Spring beans; nothing to add |
| `jpa` | `spring-boot-starter-data-jpa` |
| `jdbc`, `<dataSource>`, `<jdbcDriver>`, `<library>` | The JDBC driver as a runtime dependency; `spring.datasource.url`, `username`, `password`; Hikari pool settings under `spring.datasource.hikari.*` |
| `jms`, `wasJmsServer`, `wasJmsClient`, `<messagingEngine>`, `<jmsQueue>`, `<jmsTopic>`, `<jmsActivationSpec>` | `spring-boot-starter-jms` with a broker starter; `spring.artemis.*` (or the chosen broker's) properties; destination names as properties; `@JmsListener` concurrency in place of the activation spec |
| `websocket` | `spring-boot-starter-websocket` |
| `beanValidation` | `spring-boot-starter-validation` |
| `appSecurity`, `<basicRegistry>`, `<ldapRegistry>` | `spring-boot-starter-security` |
| `<httpEndpoint>` ports | `server.port`; the Kubernetes Service and ingress are the platform standard's |
| `ssl`, `<keyStore>` | TLS ends at the platform's ingress or mesh; in-service TLS, where required, through `spring.ssl.bundle.*` |
| `<connectionManager>`, `<executor>` thread pools | Hikari pool properties; `server.tomcat.threads.*` or virtual threads |
| `monitor`, `mpHealth`, `mpMetrics` | Actuator and Micrometer |
| `<logging>` | `logging.*` properties, to stdout |
| `<application location="...ear">` | The runnable jar |

## Tools

- **OpenRewrite**'s recipes list the mechanical renames (`javax` to `jakarta`, JUnit 4 to Jupiter). Read them as a reference for what a construct is called now. They rewrite code in place, and a slice is written fresh in the target repo, so there is nothing to run them on.
- **Konveyor / Red Hat Migration Toolkit for Applications** analyses a legacy app and reports the application-server APIs and configuration it depends on. Its report is a good source of findings during assessment.

Sources: [sources.md](sources.md).
