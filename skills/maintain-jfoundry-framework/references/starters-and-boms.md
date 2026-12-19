# Starters And BOMs

## BOM And Parent Structure

`jfoundry-boms/` is a physical source-directory grouping only. It has no aggregator POM and does not
create a published parent or inheritance boundary.

- `jfoundry-parent` is the repository's internal build parent. It imports the core
  `jfoundry-dependencies` BOM for internal modules and must not be used as a consumer-facing BOM
  parent. It may import JUnit, Jackson, OpenTelemetry, SLF4J, Mockito, and AssertJ BOMs for compiling JFoundry itself, but must not pin those GAs
  directly, or Maven would override the nearer runtime BOM. Give those BOM versions property names the runtime platform does not use.
- `jfoundry-spring-boot-parent` is the consumer-facing Boot-only parent. It directly inherits
  the supported Spring Boot parent declared in its POM and imports only `jfoundry-spring-boot-dependencies`,
  which carries the aggregate BOM for Boot consumers.
- `jfoundry-quarkus-build` is an internal Quarkus runtime build parent. It inherits `jfoundry-parent`,
  pins `quarkus.version` for Quarkus plugins and `quarkus-extension-processor`, and is not a consumer
  BOM. The Quarkus runtime aggregator inherits it and must not redeclare `quarkus.version`.
  The consumer BOM imports `quarkus-bom` with `quarkus.platform.version`. Do not reuse
  `quarkus.version` there: sibling modules that define one property for several dependencies make
  Dependabot update only one POM. The Quarkus Dependabot group must not set `update-types`, because a
  fourth numeric component such as 3.40.1.2 is excluded from every group that does.
- Dependabot follows `<modules>` only and cannot group updates across directory jobs. Do not dual-write
  `<modules>` into `jfoundry-quarkus-build` or `jfoundry-spring-boot-parent`, and do not parent a published
  BOM from either of them. Each platform instead has an unpublished model 4.0.0 reactor at
  `src/test/dependabot-reactor/pom.xml`. The Quarkus reactor modules are `jfoundry-quarkus-build` and
  `jfoundry-quarkus-dependencies`; the Spring Boot reactor modules are `jfoundry-spring-boot-parent` and
  `jfoundry-spring-boot-dependencies`. Dependabot scans those reactors instead of the split directories.
  Do not add parent coordinates to `jfoundry-quarkus-build`; its parent stays relativePath-only so
  Dependabot discards the root POM. Keep `<relativePath/>` empty on `jfoundry-spring-boot-parent`.
  Helidon and Spring Cloud have one version source each and do not need a reactor. Helidon keeps
  the only Maven ignore rule: `io.helidon:helidon-dependencies` ignores JDK-aligned Tip versions
  `>= 27` while the Java baseline is 25; move the floor in the same change that raises the baseline.
- Cloud applications use their own or a standard Maven parent compatible with the chosen Cloud line,
  import `jfoundry-spring-boot-dependencies`, and then import the official Spring Cloud and Alibaba BOMs.
- `jfoundry-foundation-dependencies` manages low-level, runtime-neutral dependency versions and
  coordinates that the selected runtime platform BOM does not already own. It does not manage
  runtime starters, deployment artifacts, runtime-specific Native Image integrations, or platform
  stacks such as JUnit, Mockito, Jackson, SLF4J, OpenTelemetry, Kafka/RabbitMQ/RocketMQ clients,
  Hibernate, and JDBC drivers.
- `jfoundry-dependencies` is the aggregate, framework-neutral public BOM. It imports only the
  framework-neutral JFoundry module coordinates and Foundation dependencies, and is the required
  JFoundry BOM for every external application.
  Applications with a platform parent still import it; Foundation no longer fights that parent for
  JUnit or Jackson versions.
- `jfoundry-spring-boot-dependencies` is the standalone Spring Boot consumer BOM. It imports
  `jfoundry-dependencies` and manages Spring Boot runtime modules. Spring Cloud applications use the
  official Spring Cloud and Alibaba BOMs alongside it. Quarkus and Helidon import
  `jfoundry-jakarta-dependencies` for their shared portable Jakarta adapters.

Every published BOM is an independent, self-describing POM: it must not inherit a JFoundry parent,
and it must directly declare its coordinates, project metadata (including licenses, developers, and
SCM), reproducible-build properties, and release profile. Keep the root POM's corresponding metadata
and release profile for its own publication lifecycle; Maven does not propagate them to independent
BOMs.

An external application using either Spring parent does not import JFoundry BOMs directly. An
application using another parent imports exactly one matching runtime BOM before
`jfoundry-dependencies`; Maven applies the first imported management entry, so this preserves the
runtime platform's tested constraints while Foundation supplies only components the platform does not manage.
Do not make a runtime BOM implicitly carry JFoundry module versions, and do not use `jfoundry-parent`
outside this repository. The Boot-only and Cloud Spring runtime BOMs are mutually exclusive. The
former combined Spring runtime coordinate is intentionally removed without a compatibility alias.

Runtime BOM overrides must be exceptional, platform-local, and documented with the upstream reason and
validation scope. The Helidon `groovy-all` release-validation override and the Helidon and Quarkus
Jackson annotations overrides are examples; they are not a general dependency-management
pattern.

## Runtime Platform Ecosystem Scope

A runtime BOM is a version-management contract for the supported runtime platform ecosystem, not only
for dependencies used directly by JFoundry runtime adapters. It may import the runtime's official
platform BOM and official Cloud or integration BOMs that business applications commonly compose with
that runtime. It never adds those libraries to an application's runtime classpath by itself; the
application still declares each selected starter or client explicitly.

`jfoundry-spring-boot-dependencies` manages the supported Spring Boot line and Spring-specific
JFoundry modules. Spring Cloud and Spring Cloud Alibaba remain official upstream BOM choices; the
Cloud application's parent or another explicit Boot BOM manages the platform line. Runtime BOM POMs are
the executable source of exact platform versions. `docs/release/compatibility.md` records the
composite supported lines and owning BOMs — Spring Boot-only follows the current stable Spring Boot
line and is validated by the full CI matrix instead — and is checked against the BOMs in CI without
requiring a documentation change for every patch release. CI logs and release evidence retain the
exact versions used by each
immutable commit or tag. This allows a Cloud application to add an appropriate Cloud starter without a
version while keeping the choice of configuration server, service discovery, traffic management, or
other platform capability explicit in the application.

Do not add every available ecosystem BOM to a runtime BOM. Add one only when all of the following hold:

1. It is an official, maintained platform or integration BOM.
2. Its supported version line is compatible with the runtime baseline managed by JFoundry.
3. The dependency-management composition is validated by a versionless consumer dependency-resolution
   check.
4. The compatibility matrix and user-facing runtime documentation record the managed version line and
   its scope.

Managing an ecosystem BOM does not mean JFoundry provides an adapter for every library in that
ecosystem. A JFoundry adapter remains a separate module, API, and runtime-verification decision.

When adding a module or third-party dependency, update the narrowest relevant BOM and any aggregate BOM that imports it.

For a third-party component family used by runtime adapters, split ownership by coordinate rather than
placing the entire family in Foundation. Foundation manages only the family's runtime-neutral artifacts.
The matching runtime BOM manages runtime starters, deployment artifacts, and runtime-specific Native
Image integrations, using the same compatible component version when appropriate. MyBatis-Plus and
Redisson follow this rule: their neutral artifacts remain in Foundation while their Spring-specific
artifacts belong in `jfoundry-spring-boot-dependencies`.
Quarkus Redisson extension coordinates `redisson-quarkus-33` and `redisson-quarkus-33-deployment`
belong in `jfoundry-quarkus-dependencies`. The Helidon integration coordinate `redisson-helidon-40`
belongs in `jfoundry-helidon-dependencies`.
Do not re-declare coordinates already managed by an imported BOM unless JFoundry needs an explicit,
verified version override. Foundation imports `jmolecules-bom` for the whole jMolecules Integrations
family, including the Spring-specific `jmolecules-spring`; no runtime BOM re-declares that coordinate.
Foundation also does not manage a coordinate that every supported runtime platform BOM already manages
and that no JFoundry module uses; `commons-codec`, `commons-lang3`, and `caffeine` are intentionally
absent because the runtime platform BOMs own those lines. `commons-collections4` stays in Foundation
because no runtime platform BOM manages it.
Do not separately override a starter's transitive dependencies unless JFoundry has an explicit,
documented compatibility reason and verifies the replacement combination. In particular,
`org.mybatis:mybatis-spring` follows `mybatis-plus-spring-boot4-starter` and is not managed by a
JFoundry BOM.

## Starter Rules

Starters are user-facing dependency entry points. They should:

- contain POM dependencies only;
- avoid Java runtime logic;
- remain capability-specific;
- avoid surprising transitive dependencies;
- make heavy capabilities explicit;
- keep each runtime's built-in local domain-event transport inside that runtime's domain-event integration. Spring `ApplicationEventPublisher` publication, Quarkus CDI delivery, and Helidon CDI delivery are the same capability, not optional starters.

## Runtime-Neutral Dependency Entry Points

Do not publish runtime-neutral starter wrappers. Consumers depend directly on the Domain, Application,
framework-neutral adapter modules, and native jMolecules architecture artifacts they use. Architecture
style is an explicit project choice: use jMolecules annotations directly instead of allowing a runtime
integration to select or combine styles implicitly. Onion annotations arrive through core modules;
Hexagonal and CQRS artifacts are explicit consumer dependencies managed by the BOM chain.

Keep runtime-managed clients, broker senders, and platform lifecycle assembly in the matching Spring,
Quarkus, or Helidon integration.

Default Spring Boot starter:

- keep `jfoundry-spring-boot-starter` minimal;
- do not implicitly include MyBatis-Plus stores, Outbox, Inbox, broker adapters, or middleware clients.

Capability starters:

- `jfoundry-domain-event-spring-boot-starter`: local domain-event dispatch. It registers
  `SpringApplicationEventDispatcher`, which publishes through Spring `ApplicationEventPublisher`.
  That matches Quarkus CDI delivery in `jfoundry-domain-event-quarkus-runtime` and Helidon CDI
  delivery in `jfoundry-domain-event-helidon`. Another `SpringApplicationEventDispatcher` replaces
  only that default. Other application `DomainEventDispatcher` beans are additive. Outbox remains
  the optional extra dispatcher.
- `jfoundry-messaging-spring-boot-starter`: messaging contracts, Spring Boot JSON support, Jackson
  serializer; it must support non-web applications without requiring a
  WebMVC or WebFlux starter.
- `jfoundry-messaging-<broker>-spring-boot-starter`: concrete broker sender adapter.
- `jfoundry-messaging-kafka-spring-boot-starter`: Kafka sender adapter.
- `jfoundry-messaging-rabbitmq-spring-boot-starter`: RabbitMQ sender adapter.
- `jfoundry-messaging-rocketmq-spring-boot-starter`: RocketMQ sender adapter.
- `jfoundry-outbox-spring-boot-starter`: Outbox core with the JDK dispatch worker.
- `jfoundry-outbox-mybatis-plus-spring-boot-starter`: JDBC Outbox store using the MyBatis-Plus transaction connection.
- `jfoundry-inbox-spring-boot-starter`: Inbox core and `InboxTemplate`.
- `jfoundry-inbox-mybatis-plus-spring-boot-starter`: JDBC Inbox store using the MyBatis-Plus transaction connection.
- `jfoundry-persistence-mybatis-plus-spring-boot-starter`: Spring Boot runtime assembly for business MyBatis-Plus persistence, not Outbox/Inbox stores.
- These three MyBatis-Plus starters also depend, without a version, on `mybatis-plus-spring-boot-native-image`. `jfoundry-spring-boot-dependencies` manages that Spring-specific coordinate; Foundation and the Cloud BOM do not. Consumers must not declare it. Its auto-configuration is inactive unless Spring AOT processing is enabled.
- `jfoundry-persistence-jpa-spring-boot-starter`: explicit Spring Boot runtime assembly for business Jakarta Persistence adapters.
- `jfoundry-restclient-spring-boot-starter`: outbound Spring `RestClient` support and HTTP logging.
- `jfoundry-webmvc-spring-boot-starter`: Web MVC ProblemDetail support.

## Before Changing A Starter

Check:

1. Is this dependency needed by every user of the starter?
2. Does it make an optional capability implicit?
3. Does it pull a broker, ORM, migration tool, or scheduler into the default path?
4. Does auto-configuration still have matching conditions?
5. Does README or `../../../docs/i18n/en/integration/getting-started.md` need an update? If the change affects localized user guidance, update the matching `../../../docs/i18n/zh/` page too.
6. Does the same capability already exist as built-in behavior in Quarkus or Helidon? If so, do not make only the Spring path optional.
7. Does the compatibility matrix need a version entry?

## Release Compatibility

For the current release line:

- Java compile target: 25
- Runtime Java baseline: 25
- Exact runtime platform and release-tool baselines: `docs/release/compatibility.md`

Do not silently move a runtime or Jakarta EE major line. Treat that as a separate compatibility line
unless the project explicitly changes release policy.
