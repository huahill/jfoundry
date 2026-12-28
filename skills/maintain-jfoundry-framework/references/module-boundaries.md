# Module Boundaries

## Core Principle

jfoundry's core modules must stay independent of concrete application runtimes. Spring, Spring Boot, Helidon,
Quarkus, CDI, Jakarta container integration, scheduling, transaction synchronization, property binding, and
auto-configuration belong outside the core. A framework-neutral infrastructure adapter may use a narrowly
scoped portable Jakarta specification API when it expresses that adapter's technical contract; this does not
permit a provider or container lifecycle dependency.

Stable, low-intrusion libraries such as jMolecules and `slf4j-api` may appear in core modules when they express framework contracts or architecture semantics.

## Module Roles

### Framework-Neutral Core

- `jfoundry-domain` aggregates the domain artifacts. Keep state transitions in `jfoundry-statemachine-core` and the dependency on primitives one-way.
- `jfoundry-domain-core`: domain building blocks, entity/value object/event/repository abstractions.
- `jfoundry-application`: application-layer contracts, CQRS annotations, event dispatch contracts, messaging SPI, Outbox/Inbox core contracts.
- `jfoundry-infrastructure`: neutral persistence, web, JDBC access, read-only framework schema verification (`jfoundry-schema-jdbc`), and capability-specific stores.
- `jfoundry-integrations`: directory for optional ORM, pure-JDBC schema migrator (`jfoundry-schema-migrator-jdbc`), Jackson, Redisson and OpenTelemetry integrations. Each module inherits the root POM directly. Keep ORM dependencies out of core, including test scope. Default starters and store adapters must never pull `jfoundry-schema-migrator-jdbc` transitively.

### Test Support

- `jfoundry-testing/jfoundry-test-support` provides reusable ArchUnit rules, test doubles, and state machine diagrams. Consumers use `test` scope. The module inherits the root POM directly.
- `jfoundry-testing/jfoundry-jdbc-tck` exercises JDBC dialects and stores against isolated test databases. Keep drivers and database provisioning in the test consumer.
- Use native jMolecules annotations for architecture styles.

### Runtime Integration

- `jfoundry-runtime/jfoundry-jakarta`: portable JAX-RS and JTA implementations shared by Jakarta-based
  runtimes, without CDI registration, provider discovery, runtime logging bridges, or container lifecycle.
- `jfoundry-runtime/jfoundry-spring/runtime`: Spring Framework adapters such as local event publishing, transaction runner, messaging sender wrappers, outbox transaction/scheduling integration, and Web MVC ProblemDetail support.
- `jfoundry-runtime/jfoundry-spring/autoconfigure/*`: capability-specific Spring Boot auto-configuration, conditions, properties, and runtime wiring.
- `jfoundry-runtime/jfoundry-spring/starters`: dependency entry points only.
- `jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests`: Spring middleware, Testcontainers, and runtime integration verification.
- `jfoundry-runtime/jfoundry-quarkus/runtime`: Quarkus runtime extension artifacts and CDI behavior.
- `jfoundry-runtime/jfoundry-quarkus/deployment`: Quarkus build-time processors and Native Image registration.
- `jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests`: Quarkus consumer and Native Image integration verification.
- `jfoundry-runtime/jfoundry-helidon/jfoundry-*-helidon`: direct capability modules for Helidon MP CDI,
  JTA, JAX-RS, scheduling, and JPA runtime behavior; Helidon has no intermediate `runtime` or `deployment`
  source directory.
- `jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests`: Helidon MP consumer and Native Image integration verification.

### Runtime Capability Naming And Decomposition

- Name inbound HTTP server capabilities `web` and outbound HTTP client capabilities `restclient`.
- Spring uses `jfoundry-http-spring` for shared HTTP support, `jfoundry-webmvc-spring` for inbound
  Spring MVC behavior, and `jfoundry-restclient-spring` for outbound `RestClient` behavior.
- Quarkus capability extensions use matching `jfoundry-<capability>-quarkus-runtime` and
  `jfoundry-<capability>-quarkus-deployment` artifacts.
- Helidon capability adapters use `jfoundry-<capability>-helidon` without a `-runtime` suffix; Helidon
  does not have a Quarkus-style deployment artifact.
- Helidon transaction, local domain-event, and aggregate-persistence-context integration is split into
  `jfoundry-transaction-helidon`, `jfoundry-domain-event-helidon`, and `jfoundry-persistence-helidon`.
  The optional `jfoundry-domain-event-persistence-bridge-helidon` and
  `jfoundry-domain-event-outbox-helidon` modules are separate compositions; generic
  `jfoundry-outbox-helidon` does not depend on Domain Event.
- Quarkus transaction, local domain-event, and aggregate-persistence-context integration uses the matching
  `jfoundry-transaction-quarkus-*`, `jfoundry-domain-event-quarkus-*`, and
  `jfoundry-persistence-quarkus-*` runtime/deployment pairs.

Runtime-specific middleware, Testcontainers, database/broker compatibility, and profile-driven checks belong
in the affected runtime's direct `jfoundry-<runtime>-integration-tests` module. Framework-neutral tests belong
beside the core or infrastructure implementation they verify.

## Dependency Direction

Allowed direction:

```text
domain / architecture
  <- application
  <- infrastructure adapters
  <- spring runtime adapters
  <- boot auto-configuration
  <- starters
```

Practical rules:

- Domain must not depend on Spring, MyBatis, JPA, Jakarta APIs, broker clients, Jackson object mapping details,
  or runtime integration.
- Application modules define contracts and framework-neutral services. They may depend on domain abstractions and jMolecules semantics.
- Infrastructure modules implement or consume application/domain contracts without registering Spring Boot
  auto-configuration. They may depend on a portable Jakarta specification API such as Jakarta Validation when
  the dependency is capability-specific and does not add a provider or runtime container.
- Consumers select Domain, Application, architecture-style, and framework-neutral adapter modules directly.
- Spring runtime modules may depend on application contracts and framework-neutral adapters.
- Jakarta shared adapter modules may depend on portable Jakarta or MicroProfile specification APIs and core
  contracts, but must not depend on Spring, Quarkus, Helidon, providers, or runtime lifecycle implementations.
- Helidon runtime modules may depend on application contracts and framework-neutral adapters, but must not
  introduce a Quarkus deployment layer or Spring Boot starter semantics.
- Boot auto-configuration wires beans, conditions, properties, and integration defaults.
- Starters depend on modules; they do not contain Java runtime behavior.

## Internal Architecture Style

jfoundry framework internals use Onion simplified:

- `io.huahill.jfoundry.domain..` is the domain ring.
- `io.huahill.jfoundry.application..` is the application ring.
- `io.huahill.jfoundry.infrastructure..` is the infrastructure ring, together with the shared HTTP (`http..`),
  inbound web (`web..`, `webmvc..`), and Problem Details (`problem..`) adapter packages.

Declare the matching ring annotation on every adapter package, including runtime adapter packages under
`jfoundry-jakarta` and `jfoundry-runtime`, and declare `jmolecules-onion-architecture` in the POM of a module that
uses a ring annotation. Spring Boot auto-configuration and Quarkus deployment modules are assembly code and belong
to no ring.

Use jMolecules architecture annotations internally. The JFoundry wrapper annotations remain public facades for business projects.

`FrameworkModuleRules` enforce these boundaries. The framework and each `jfoundry-<runtime>-integration-tests` module
apply them to the classes on their classpath in `FrameworkModuleArchitectureTest`. When adding a runtime adapter
module, put it on the matching integration test module's test classpath so that the self-check sees it; for Helidon,
also exclude it from the default surefire execution so that the `@HelidonTest` container does not load it.

## Red Flags

- A Domain or Application module starts depending on `spring-*`, `spring-boot-*`, servlet APIs, scheduling APIs,
  CDI, Jakarta APIs, or runtime lifecycle APIs.
- An infrastructure module adds a Jakarta provider, CDI/JAX-RS/JTA container integration, or another runtime
  lifecycle dependency under the label of a portable specification API.
- An adapter module adds `AutoConfiguration.imports`.
- A starter module gains Java source with runtime behavior.
- A default starter starts pulling broker clients, Outbox store adapters, Inbox store adapters, or MyBatis-Plus stores implicitly.
- Outbox/Inbox persistence data starts extending aggregate persistence abstractions.
- Boot auto-configuration is marked as an Onion ring package.
- A runtime, HTTP, or web adapter package declares no Onion ring, or a Quarkus deployment package is marked as one.

## Embedded workflow ownership

Keep the immutable plan, task attempts, stage transitions and recovery rules in `jfoundry-workflow-core`.
Use `jfoundry-workflow-engine` for transaction boundaries, handler registration, dispatch and lifecycle events.
Keep the row protocol in `jfoundry-workflow-jdbc`. Runtime adapters supply the transaction-bound
connection, wakeups and shutdown. Keep business permissions, evidence and remote polling in the consumer.
Exercise rollback, stale workers, stale waits, unknown outcomes and persisted codec values on supported native
images. Verify both ORM integrations guard Outbox settlement by token and dead-letter reactivation by prior state.
