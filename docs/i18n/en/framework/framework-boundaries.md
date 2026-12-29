# Framework Boundaries

This document is for maintainers and contributors. It defines where framework code belongs and how
jfoundry keeps its core independent of runtime frameworks.

## Core Decision

jfoundry core modules must not depend on application runtimes such as Spring, Spring Boot, Helidon,
Quarkus, Micronaut, CDI, or Jakarta EE runtime integration APIs. Stable low-intrusion libraries
such as jMolecules and `slf4j-api` may appear in core modules when they express contracts.

`jfoundry-core`, `jfoundry-integrations`, `jfoundry-runtime`, and `jfoundry-testing` are directories
without aggregator POMs. The root POM lists the domain, application, and infrastructure aggregators
under `jfoundry-core`. Consumers use the standalone module under `jfoundry-testing` only in tests.

`jfoundry-runtime` groups outer runtime adapters.
`jfoundry-jakarta` contains portable JAX-RS and JTA implementations shared by Jakarta-based runtimes;
it does not own CDI registration or a container lifecycle. Spring uses `runtime/`, `autoconfigure/`, and
`starters/`; Quarkus uses `runtime/` and `deployment/`; each runtime also has one direct
`jfoundry-<runtime>-integration-tests` module.

Framework internals declare Onion Simple rings with jMolecules annotations. `io.huahill.jfoundry.domain..`
is the domain ring and `io.huahill.jfoundry.application..` is the application ring. The infrastructure
ring covers `io.huahill.jfoundry.infrastructure..` plus the shared HTTP, inbound web, and Problem
Details adapter roots `http..`, `web..`, `webmvc..`, and `problem..`. Runtime adapters under
`jfoundry-jakarta` and `jfoundry-runtime` declare `@InfrastructureRing` on their packages. Spring Boot
auto-configuration and Quarkus deployment modules are assembly code and belong to no ring.
`FrameworkModuleRules` enforce these boundaries, and each `jfoundry-<runtime>-integration-tests`
module applies them to the modules on its classpath.

## Module Roles

| Area | Modules |
|------|---------|
| Domain | `jfoundry-domain-core`, `jfoundry-statemachine-core`, `jfoundry-workflow-core` |
| Test support | `jfoundry-test-support`, `jfoundry-jdbc-tck` (`test` scope) |
| Application contracts | `jfoundry-application-core`, `jfoundry-transaction-core`, `jfoundry-domain-event-core`, `jfoundry-messaging-core`, `jfoundry-outbox-core`, `jfoundry-domain-event-outbox-core`, `jfoundry-inbox-core`, `jfoundry-workflow-engine` |
| Core infrastructure | `jfoundry-persistence-core`, `jfoundry-domain-event-persistence-bridge`, `jfoundry-web`, `jfoundry-jdbc`, `jfoundry-workflow-jdbc`, `jfoundry-inbox-jdbc`, `jfoundry-outbox-jdbc` |
| Optional integrations | `jfoundry-persistence-jpa`, `jfoundry-persistence-mybatis-plus`, `jfoundry-lock-redisson`, `jfoundry-messaging-jackson`, `jfoundry-observability-otel` |
| Shared Jakarta adapters | `jfoundry-http-jaxrs`, `jfoundry-web-jaxrs`, `jfoundry-restclient-jaxrs`, `jfoundry-transaction-jta`, `jfoundry-domain-event-jta`, `jfoundry-lock-el` |
| Spring runtime integration | `jfoundry-runtime/jfoundry-spring/runtime/*` |
| Spring Boot integration | `jfoundry-runtime/jfoundry-spring/autoconfigure/*`, `jfoundry-runtime/jfoundry-spring/starters/*` |
| Spring integration tests | `jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests` |
| Quarkus runtime integration | `jfoundry-runtime/jfoundry-quarkus/runtime/*`, `deployment/*` |
| Quarkus integration tests | `jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests` |
| Helidon MP runtime integration | Direct `jfoundry-runtime/jfoundry-helidon/jfoundry-*-helidon` capability modules |
| Helidon integration tests | `jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests` |

## Runtime Capability Naming

Inbound HTTP server adapters use `web` and outbound HTTP client adapters use `restclient`. Quarkus
extensions retain the `-runtime` and `-deployment` suffixes because those artifacts form a real
Quarkus extension pair. Helidon capability artifacts use `jfoundry-<capability>-helidon` without a
`-runtime` suffix because Helidon has no corresponding deployment artifact.

Spring keeps shared HTTP logging policy adaptation in `jfoundry-http-spring`, inbound Spring MVC
behavior in `jfoundry-webmvc-spring`, and outbound `RestClient` behavior in
`jfoundry-restclient-spring`. The matching Spring Boot auto-configuration and starter modules remain
capability-specific.

Transaction, local domain-event, and aggregate-persistence-context integration is capability-specific
in both Jakarta runtimes. Quarkus uses matching `jfoundry-transaction-quarkus-*`,
`jfoundry-domain-event-quarkus-*`, and `jfoundry-persistence-quarkus-*` runtime/deployment pairs.
Helidon uses `jfoundry-transaction-helidon`, `jfoundry-domain-event-helidon`, and
`jfoundry-persistence-helidon` without deployment artifacts.

Domain Event, Persistence, and Outbox are independent capabilities. `jfoundry-domain-event-core`
models the in-process fact and dispatch lifecycle; `jfoundry-persistence-core` exposes only the
event-neutral `AggregatePersistenceObserver` completion hook; and `jfoundry-outbox-core` owns the
generic message state machine, store contract, dispatch, retry, recovery, and cleanup. The optional
`jfoundry-domain-event-persistence-bridge` adapts successful persistence to `DomainEventContext` so
applications keep automatic event collection without coupling generic Persistence to Domain Event.
The optional `jfoundry-domain-event-outbox-core` maps selected Domain Events to stable integration
messages and appends them through the generic Outbox contract.

## Placement Rules

- Spring Framework lifecycle, transaction synchronization, scheduling, event publishing, MVC APIs,
  and Spring-side client wrappers belong under `../../../../jfoundry-runtime/jfoundry-spring/runtime`.
- Spring Boot conditions, `@ConfigurationProperties`, bean wiring, metadata, and
  `AutoConfiguration.imports` belong in their capability-specific module under `../../../../jfoundry-runtime/jfoundry-spring/autoconfigure`.
- Spring middleware and Testcontainers verification belongs in
  `jfoundry-runtime/jfoundry-spring/jfoundry-spring-integration-tests`.
- Portable JAX-RS filtering and body logging, Jakarta Transactions execution, and JTA domain-event
  coordination shared by multiple runtimes belong under `jfoundry-runtime/jfoundry-jakarta`. These modules
  do not register CDI beans or providers; concrete runtimes remain responsible for discovery, lifecycle,
  configuration keys, logging bridges, build-time processing, and Native Image integration.
- Quarkus runtime and Native Image verification belongs in
  `jfoundry-runtime/jfoundry-quarkus/jfoundry-quarkus-integration-tests`. Future Quarkus
  middleware or Testcontainers verification belongs in the same module.
- Helidon CDI lifecycle, JTA, JAX-RS, scheduling, and JPA integration belong in direct capability modules under
  `jfoundry-runtime/jfoundry-helidon`; current Native Image verification belongs in
  `jfoundry-runtime/jfoundry-helidon/jfoundry-helidon-integration-tests`. Future Helidon middleware
  or Testcontainers verification belongs in the same module. Helidon has no intermediate `runtime`
  directory, JFoundry deployment module, or starter layer.
- Consume Domain, Application, and framework-neutral adapter modules directly.
  Runtime-specific starters are dependency entry points only and must not contain runtime behavior.
- Core infrastructure lives under `jfoundry-core/jfoundry-infrastructure`. Optional technology adapters live under
  `jfoundry-integrations`. Like `jfoundry-runtime`, this is a directory group. Its direct children inherit the root POM.
- Broker client `MessageSender` adapters belong to their runtime integration. The application-layer
  `MessageSender` and `SendResult` contracts remain runtime-neutral.
- Runtime-specific middleware integration tests and Testcontainers compatibility checks belong in the affected
  runtime's direct integration-test module. Framework-neutral tests stay next to their core or infrastructure
  implementation.

## Dependency Management Boundaries

`jfoundry-foundation-dependencies` owns only runtime-neutral libraries and test utilities that the
selected runtime platform BOM does not already manage. A component family may have neutral coordinates
in Foundation while its runtime-specific starters, deployment artifacts, or Native Image integrations
remain outside it. For example, Foundation manages the neutral MyBatis-Plus, Redisson, and
jMolecules coordinates, but it does not manage their Spring-specific artifacts.

Foundation must not re-declare platform stacks already owned by Spring Boot, Quarkus, or Helidon BOMs,
including JUnit, Mockito, Jackson, SLF4J, OpenTelemetry, Kafka/RabbitMQ/RocketMQ clients, Hibernate,
and JDBC drivers. Those versions follow the selected runtime. The root `jfoundry-parent` may import JUnit, Jackson, OpenTelemetry, SLF4J, Mockito, and AssertJ BOMs for compiling JFoundry itself.
It must not pin those GAs directly, or Maven would override the nearer runtime BOM. The BOM version properties use names the runtime platform does not already define.

The public `jfoundry-dependencies` BOM owns DDD, test support, and framework-neutral modules.
Runtime BOMs own their matching runtime modules: `jfoundry-spring-boot-dependencies` owns Spring
Boot integration coordinates, `jfoundry-quarkus-dependencies` owns Quarkus coordinates, and
`jfoundry-helidon-dependencies` owns Helidon coordinates. Quarkus and Helidon import the shared
`jfoundry-jakarta-dependencies` BOM for portable Jakarta adapters. Runtime BOMs remain independent
from the aggregate and Foundation BOMs. A runtime BOM may carry a narrow, documented compatibility
override when its official platform BOM would otherwise break a Foundation-managed neutral component;
the Helidon and Quarkus Jackson annotations overrides, and the Helidon Testcontainers core override, are such exceptions.

Test dependencies follow the same boundary. Core modules may use runtime-neutral JUnit, AssertJ, Mockito,
H2, or native persistence-framework test support. Tests that bootstrap Spring, Quarkus, or Helidon belong
in the matching direct runtime integration-test module and declare that runtime's test stack there.

Jakarta specifications are not application runtimes by themselves. A framework-neutral infrastructure
adapter may depend narrowly on a portable specification API when that API expresses the adapter's technical
contract; `jfoundry-web` using the optional Jakarta Validation API to convert `ConstraintViolation` values is
one example. This allowance does not apply to Domain or Application modules. Portable container-facing
implementations shared by more than one runtime belong in `jfoundry-jakarta`, not Core; CDI lifecycle,
runtime registration, providers, and runtime exception classification remain in the concrete runtime adapters.

CI runs `scripts/verify-dependency-boundaries.sh` before Maven tests. The XML-aware checker scans every
reactor POM, including test dependencies and dependency management, and rejects cross-runtime coordinates,
runtime dependencies in Core, and runtime-specific coordinates in Foundation. Its fixture suite and the
workflow self-check make removal or weakening of this gate visible in CI.

## Java Nullness Contracts

Domain, Application, and selected Infrastructure public contracts use JSpecify `@NullMarked` to make
reference types non-null by default. The selected Infrastructure surface is persistence lookup and
request-correlation. Runtime assembly, auto-configuration, deployment processors, and integration-test
packages stay unmarked unless they expose a public nullable contract.

Public API positions that legitimately accept or return `null` use `@Nullable`; examples include a missing
aggregate from `AggregateRepository.findById`, optional message routing keys, optional request-correlation
input, and optional Outbox/Inbox state. Lookups that already return `Optional` keep that shape instead of
`null`. Mutable persistence carriers such as `InboxMessage`, `OutboxMessage`, and JPA/MyBatis mapping types
remain `@NullUnmarked` at the class boundary because their no-argument construction and mapper hydration
create a temporarily incomplete object. Their stable optional properties are still annotated explicitly.

These annotations are Java static-analysis metadata. They do not perform runtime validation and do not
replace constructor checks, `Objects.requireNonNull`, domain invariants, or Jakarta Validation at an HTTP or
container boundary. New Domain, Application, persistence, and request-correlation packages should be
`@NullMarked`; use `@Nullable` only when `null` is part of the supported contract, and use `@NullUnmarked`
only as a narrow migration boundary for a lifecycle that cannot yet express a sound static contract.

## Reliable Messaging Boundary

`jfoundry-outbox-core` owns the generic message model, store contract, dispatch service, retry/backoff
contract, and state machine. It does not depend on Domain Event.

`jfoundry-domain-event-outbox-core` owns only the optional Domain Event-to-Outbox mapping: externalization
rules, routing, payload mapping, and `DomainEventOutboxRecorder`. It does not replace the generic Outbox
state machine and it is not required for in-process Domain Event dispatch.

`jfoundry-domain-event-persistence-bridge` is an optional adapter between successful aggregate persistence
and Domain Event collection. It is not a persistence core and generic persistence does not depend on it.

`jfoundry-outbox-spring-boot-autoconfigure` owns Outbox configuration properties, conditions, and bean
wiring, including starting `JdkOutboxWorker`. `OutboxDispatcherProperties` and related properties live
there because property binding is a Boot concern. `jfoundry-domain-event-outbox-spring` owns the optional
Domain Event-to-Outbox dispatcher. The explicit combination is selected only when an application needs
both capabilities.

Workflow, Inbox and Outbox use `jfoundry-workflow-jdbc`, `jfoundry-inbox-jdbc` and `jfoundry-outbox-jdbc`.
The runtime supplies the business transaction's connection through `JdbcConnectionAccess`. Applications own
schema migrations. The supported production databases are MySQL and PostgreSQL. H2 is for local tests.
Each borrowed connection selects its [JDBC dialect](../persistence/jdbc-dialects.md). Unmatched or ambiguous products fail before the store executes SQL. Inbox also requires a matching atomic insert strategy.

Implementation mechanics and database limitations belong in the [JPA implementation guide](../persistence/jpa.md).
The capability state model and SQL-template policy belong in [Reliable Messaging](../capabilities/reliable-messaging.md).

## Merge Verification

All changes enter `main` through a pull request and GitHub's `Squash and merge` strategy; direct pushes are
not permitted. The squash commit subject is the pull request title. The always-running `Merge gate` is the
required status check. Documentation-only changes (`README.md`, `README_ZH.md`, `AGENTS.md`, `docs/**`, and
`skills/**`) run the documentation checks and skip repository metadata,
Dependency Review, and the full Java/runtime matrix. A pull request that also changes any other path is a code
change. For any code change, it requires repository metadata,
Dependency Review for pull requests, unit tests, packaging, Maven 4 compatibility, and every applicable
runtime middleware and Native Image job for the changed scope to succeed (pushes to `main` and manual
dispatches always run the complete runtime matrix). A skipped, cancelled, or failed required job does not
satisfy the gate.

Contributors should run the CI-equivalent stage for the capability they change before pushing a branch. Local
verification reduces feedback time but cannot replace the server-side gate.

## Acceptance Criteria

- Domain and Application modules have no compile/provided dependency on Spring, Spring Boot, Helidon,
  Quarkus, Micronaut, CDI, Jakarta APIs, broker clients, or persistence framework details. Infrastructure
  adapters may use a narrowly scoped portable Jakarta specification API but not container integration APIs.
- Adapter modules do not register Spring Boot auto-configuration directly.
- Starters remain lightweight dependency choices.
- Future runtime integrations can reuse core SPI and framework-neutral adapters without depending
  on Spring Boot.
- Jakarta-based runtimes reuse `jfoundry-jakarta` implementations while retaining runtime-local registration,
  lifecycle, configuration, logging, build-time, and Native Image behavior.
- Foundation manages only runtime-neutral coordinates; each runtime BOM owns its matching ecosystem.
- Core tests do not obtain runtime test frameworks through broad starter dependencies.
- Domain, Application, persistence, and request-correlation packages declare Java nullness defaults with JSpecify and explicitly annotate
  supported nullable API positions.
