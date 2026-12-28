# Capability Catalog

Choose JFoundry by the business capability required, then select the matching runtime entry point.
The coordinates below are consumer dependencies. Domain, application, architecture, and framework-neutral
adapter modules are selected directly; runtime-specific wiring is selected through the matching runtime entry point.

Every application imports `jfoundry-dependencies` and its matching runtime BOM as described in
[Getting Started](../integration/getting-started.md). The matrix identifies the next dependency to
add; detailed guides describe required companion modules, persistence stores, transports, and
configuration.

| Capability | Use it when | Spring Boot | Quarkus | Helidon MP | Guide |
|---|---|---|---|---|---|
| Domain modeling | The business model needs aggregates, value objects, domain events, and explicit invariants. | `jfoundry-domain-core` | `jfoundry-domain-core` | `jfoundry-domain-core` | [Modeling](../modeling/index.md) |
| Application services | Use cases need explicit application boundaries. Add CQRS, transactions, or domain-event modules only when required. | `jfoundry-application-core` | `jfoundry-application-core` | `jfoundry-application-core` | [Getting Started](../integration/getting-started.md) |
| Workflow | An embedded engine coordinates durable tasks and external waits. | `jfoundry-workflow-jpa-spring-boot-starter` or `jfoundry-workflow-mybatis-plus-spring-boot-starter` | `jfoundry-workflow-jpa-quarkus-runtime` | `jfoundry-workflow-jpa-helidon` | [Workflow](workflow.md) |
| Executable architecture rules | The project needs reusable ArchUnit checks for Hexagonal or Onion boundaries. | `jfoundry-test-support` (test scope) | `jfoundry-test-support` (test scope) | `jfoundry-test-support` (test scope) | [ArchUnit Architecture Rules](../framework/archunit-rules.md) |
| Application transactions | A use case needs a runtime transaction boundary. | `jfoundry-transaction-spring-boot-starter` | `jfoundry-transaction-quarkus-runtime` | `jfoundry-transaction-helidon` | [Application Transactions](application-transactions.md) |
| Domain Event dispatch | The model records explicit business facts for in-process handling. | `jfoundry-domain-event-spring-boot-starter` | `jfoundry-domain-event-quarkus-runtime` | `jfoundry-domain-event-helidon` | [Domain Events](../modeling/domain-event.md) |
| Aggregate persistence | An aggregate needs JPA or MyBatis-Plus persistence without turning repositories into generic query APIs. | `jfoundry-persistence-jpa-spring-boot-starter` or `jfoundry-persistence-mybatis-plus-spring-boot-starter` | `jfoundry-persistence-jpa-quarkus-runtime` | `jfoundry-persistence-jpa-helidon` | [Aggregate Persistence](aggregate-persistence.md) |
| Web and REST client | HTTP APIs need RFC 9457 problem responses or safe inbound/outbound diagnostic logging. | `jfoundry-webmvc-spring-boot-starter` or `jfoundry-restclient-spring-boot-starter` | `jfoundry-web-quarkus-runtime` or `jfoundry-restclient-quarkus-runtime` | `jfoundry-web-helidon` or `jfoundry-restclient-helidon` | [Web](web.md) |
| Request correlation | HTTP applications need a consistent `X-Request-Id`, request context, and log correlation. | Select with the Web MVC entry point | Select with the Web entry point | Select with the Web entry point | [Request Correlation](request-correlation.md) |
| Direct message delivery | The application needs to publish to a broker without durable Outbox recording. | `jfoundry-messaging-spring-boot-starter` plus one broker starter | `jfoundry-messaging-kafka-quarkus-runtime` or `jfoundry-messaging-rabbitmq-quarkus-runtime` | `jfoundry-messaging-kafka-helidon` or `jfoundry-messaging-rabbitmq-helidon` | [Message Delivery](message-delivery.md) |
| Reliable messaging | A message must be recorded transactionally, dispatched later, or processed idempotently. | Outbox capability plus an explicit store and sender, or Inbox capability plus a store | `jfoundry-outbox-quarkus-runtime` or `jfoundry-inbox-jpa-quarkus-runtime` | `jfoundry-outbox-helidon` or `jfoundry-inbox-jpa-helidon` | [Reliable Messaging: Outbox And Inbox](reliable-messaging.md) |
| Command idempotency | Write commands need fingerprint-checked replay for local transactions (Mode A) or non-transactional remote calls with reconciliation (Mode B). | `jfoundry-idempotency-jpa-spring-boot-starter` or `jfoundry-idempotency-mybatis-plus-spring-boot-starter` | `jfoundry-idempotency-jpa-quarkus-runtime` | `jfoundry-idempotency-jpa-helidon` | [Command Idempotency](idempotency.md) |
| Framework schema management | Active JDBC stores need read-only startup schema verification (default) and optional pure-JDBC online DDL migration. | Included with JDBC store starters (`jfoundry-schema-spring-boot-autoconfigure`); optional `jfoundry-schema-migrator-jdbc` | Included with JPA store extensions (`jfoundry-schema-quarkus-runtime`); optional `jfoundry-schema-migrator-jdbc` | Included with JPA store adapters (`jfoundry-schema-helidon`); optional `jfoundry-schema-migrator-jdbc` | [Framework Schema Management](../persistence/schema-management.md) |
| Domain Event to Outbox | A selected Domain Event must become a reliable cross-process integration message. | `jfoundry-domain-event-outbox-spring-boot-starter` | `jfoundry-domain-event-outbox-quarkus-runtime` | `jfoundry-domain-event-outbox-helidon` | [Reliable Messaging: Outbox And Inbox](reliable-messaging.md) |
| Distributed locking | A use case needs cross-instance coordination after database constraints and idempotency are insufficient. | `jfoundry-lock-redisson-spring-boot-starter` | `jfoundry-lock-redisson-quarkus-runtime` | `jfoundry-lock-redisson-helidon` | [Distributed Locks](distributed-locks.md) |
| Observability | Framework operations need bounded metrics and tracing without exposing business identifiers. | `jfoundry-observability-spring-boot-starter` | `jfoundry-observability-otel` | `jfoundry-observability-otel` | [Observability](observability.md) |

`Not provided` means JFoundry does not currently publish an assembly for that runtime. Applications
can still implement their own outer adapter against the framework-neutral contracts; this is not an
implicit support claim.

## Selection Rules

- Select only the capability entry points a business use case needs. The base runtime integration
  does not implicitly add persistence, a broker, Outbox, Inbox, locking, or scheduling.
- A capability may require an explicit companion choice. For example, an Outbox runtime needs a
  selected store and a real `MessageSender`; a persistence entry point needs the application's
  datasource and migration.
- Use the runtime guides for runtime-specific configuration and replacement rules. They are not the
  primary capability-selection catalog.
- Review [Adoption Readiness and Validated Scope](../integration/adoption-readiness.md) before
  treating a runtime and capability combination as a production support claim.
