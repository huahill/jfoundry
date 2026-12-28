# Reliable Messaging: Outbox And Inbox

Transactional Outbox records a broker message in the same database transaction as the business
change, then dispatches it later. Domain events are an independent in-process fact model; they do
not require Outbox. See [Domain Events](../modeling/domain-event.md). Compose the two only when a
captured domain event must reach another process reliably. In-process event handling does not need Outbox. Use `OutboxTemplate` for integration
messages that are not derived from domain events. Inbox provides consumer-side idempotency for a
message and consumer combination.

For direct broker publication and transport selection, see [Message Delivery](message-delivery.md).
Reliable messaging composes that selected transport with Outbox recording and optional Inbox
idempotency; it does not itself select a broker.

![transactional-outbox.png](../../assets/outbox/transactional-outbox.png)

## Compose The Capability

Outbox is assembled from separate choices. An ORM or scheduler suffix identifies one adapter for
the capability; it does not identify a complete Outbox solution.

| Decision | Purpose | Spring Boot selection |
|---|---|---|
| Outbox capability | Records generic integration messages, recovers, cleans up, and coordinates dispatch | `jfoundry-outbox-spring-boot-starter` |
| Domain Event Outbox composition | Maps selected Domain Events to generic Outbox messages | `jfoundry-domain-event-outbox-spring-boot-starter` |
| Store adapter | Persists `OutboxMessageStore` records | `jfoundry-outbox-jpa-spring-boot-starter`, `jfoundry-outbox-mybatis-plus-spring-boot-starter`, or an application implementation |
| Dispatch worker | Periodically claims and sends recorded messages | Built into the Outbox capability through `JdkOutboxWorker` |
| Message transport | Sends the claimed payload | A broker-specific `jfoundry-messaging-*-spring-boot-starter` or an application `MessageSender` |

Aggregate persistence is a separate choice. A `jfoundry-persistence-*-spring-boot-starter` persists
business aggregates; a `jfoundry-outbox-*-spring-boot-starter` persists Outbox records. Selecting one
does not select the other.

These are separate responsibilities, not necessarily separate direct Maven declarations. The
built-in store starters include `jfoundry-outbox-spring-boot-starter` transitively, so an
application does not declare it again. That dependency is Spring Boot assembly convenience; the
store remains replaceable. `OutboxDispatcher` is the dispatch service port, and `JdkOutboxWorker`
is the process-local timer that invokes it on Spring, Quarkus, and Helidon. Set
`jfoundry.outbox.dispatcher.enabled=false` only for recorder-only processes.

The explicit Domain Event Outbox composition is separate from both capabilities. The Spring
combination starter includes Domain Event, generic Outbox, the persistence bridge, and the Domain
Event Outbox auto-configuration. Quarkus and Helidon expose the equivalent explicit modules
`jfoundry-domain-event-outbox-quarkus-runtime` and `jfoundry-domain-event-outbox-helidon`; their
generic Outbox modules do not register Domain Event beans. A Domain Event-only application therefore
does not get an Outbox recorder, and a generic Outbox-only application does not get a Domain Event
context or dispatcher.

Applications should not schedule `OutboxDispatcher` themselves. The runtime adapter starts
`JdkOutboxWorker` when Outbox dispatch is enabled.

## Event Flow

The flow below is the optional composition: captured domain events become Outbox rows. Outbox
itself does not require a domain event; `OutboxTemplate` records explicit integration messages on
the same store and dispatcher path.

```text
aggregate explicitly records domain event
  -> automatic runtime drains events after the successful outermost application-service boundary
     (or a manual dispatcher drains them)
  -> externalization selects topic, key, and payload
  -> Outbox row is written in the same database transaction
  -> dispatcher claims and sends through MessageSender
  -> consumer uses InboxTemplate for idempotency
```

Automatic event collection does not infer domain facts from persistence changes or object state.
The aggregate's business behavior explicitly records a fact with `recordEvent(...)`; in an automatic
runtime, application business code does not normally call `drainEvents()`. That method remains the
framework-neutral handoff SPI for runtime integrations and deliberate manual dispatch.

There are two automatic externalization paths. Mark a deliberately stable public domain-event
contract with `@Externalized` to serialize that event directly. `@Externalized` and
`@MessageRouting` declare only a static topic; they do not read event properties, and an
annotation-recorded row has no message key or aggregate metadata. For a versioned integration
contract, or whenever a key or aggregate type, id, and version are required, provide a
`DomainEventExternalizer<E>` bean: it maps an automatically captured domain event to zero or
more `ExternalizedEvent` values, and the framework serializes and appends them in the current
transaction. Each mapped value supplies a stable `payloadType`, payload, topic, key, and optional
aggregate metadata. The source event supplies the origin event id and `occurredAt`; each
mapped Outbox row receives its own `event_id`. For `@Externalized` events, the stored and
on-wire `payloadType` is the destination topic.

A matching externalizer takes precedence over `@Externalized`, including when it deliberately returns
no messages, so a domain event is never written twice through both paths. When no externalizer matches,
the existing opt-in annotation path remains unchanged. Mapping failures and invalid mapped metadata fail
the business transaction. `OutboxTemplate` remains available for integration messages not derived from
a captured domain event; it participates in the caller's transaction and neither starts one nor sends
synchronously.

## Payload Contract

Treat `payloadType` as a stable contract name rather than a Java class name. Dispatch copies that
contract name onto the envelope header `jfoundry.payload-type`; consumers should deserialize from
that envelope contract, not from a Java class name. Select a payload serializer that keeps
the wire format portable and does not expose JVM type names.

## Outbox State Machine

- `PENDING`: written and waiting for dispatch.
- `DISPATCHING`: claimed by a dispatcher.
- `PUBLISHED`: sent successfully.
- `FAILED`: this attempt failed and the message awaits retry.
- `DEAD_LETTERED`: retry limits were exceeded.

Recovery returns stuck `DISPATCHING` messages to `PENDING`. Cleanup deletes expired terminal
records only. Runtime-specific dispatch triggers and maintenance scheduling are implementation
concerns.

## Runtime Transaction Boundaries

`OutboxTemplate.append(...)` joins the business transaction; it never starts an independent
transaction. Normally select the same persistence technology for business data and the Outbox
store, and ensure both writes participate in the same local transaction.

In the Spring Boot runtime, dispatch uses three independent short database
transactions: claim records, send each claimed payload outside a database transaction, then mark
the result. Recovery and each cleanup batch also run in independent transactions. This applies to
the JDBC stores via either JPA or MyBatis-Plus.

`InboxTemplate` first claims a delivery in a new transaction. The handler and its `PROCESSED`
transition run in a second independent transaction. When the handler fails, that transaction rolls
back and a new transaction records `FAILED` before the original exception is rethrown. Boot creates
the transactional template only when a `TransactionRunner` is available. Direct construction with
`new InboxTemplate(store)` remains a manual-runtime API: the caller must provide the transaction
boundaries required by its store.

## Inbox Ownership And Recovery

Inbox persists a lease (`claimed_at`) and opaque claim token (`claim_token`) while a delivery is
`PROCESSING`. The handler owner must present that token to record either `PROCESSED` or `FAILED`.
This prevents an expired worker from overwriting the result of a newer owner. A redelivery claims a
`FAILED` record immediately; an active `PROCESSING` record is skipped until its lease has expired,
at which point it can be reclaimed with a new token. A handler failure is recorded as `FAILED` and
then rethrown so the broker's retry, negative-acknowledgement, and dead-letter policy remains in
control. The table change requires application migrations to add `claimed_at`, `claim_token`, and
the `(status, claimed_at)` lookup index.

## SQL Templates And Schema Verification

Full creation templates are packaged under `jfoundry/sql/` (`jfoundry-outbox-core` owns Outbox paths
and `jfoundry-inbox-core` owns the common Inbox path). In the default `MANUAL` mode, JFoundry runs
read-only startup schema verification without DDL privileges and never auto-creates tables. Copy the
needed template into the application's migration process, or opt into `jfoundry-schema-migrator-jdbc`
as described in [Framework Schema Management](../persistence/schema-management.md). Both stores derive
their physical table names from `jfoundry.outbox.table-prefix` and `jfoundry.inbox.table-prefix`
(default `jfoundry_`):

```text
jfoundry/sql/outbox/mysql/create_outbox_event.sql
jfoundry/sql/outbox/postgresql/create_outbox_event.sql
jfoundry/sql/inbox/common/create_inbox_message.sql
```

## Implementation Guides

| Need | Guide |
|------|-------|
| Outbox and Inbox stores through JPA connections | [JPA](../persistence/jpa.md) |
| MyBatis-Plus Outbox and Inbox stores | [MyBatis-Plus](../persistence/mybatis-plus.md) |
| Quarkus Outbox runtime and Kafka delivery, with optional Domain Event Outbox composition | [Quarkus](../runtimes/quarkus.md) |
| Helidon MP Outbox runtime and Kafka or RabbitMQ delivery, with optional Domain Event Outbox composition | [Helidon MP](../runtimes/helidon.md) |
| Spring Boot capability assembly and dispatcher configuration | [Spring Boot](../runtimes/spring-boot.md) |

Use [Spring Boot Auto-configuration](../reference/spring-boot-autoconfiguration.md) as the lookup
for starters, properties, and registration conditions.

## Delivery ownership

Implementations of `OutboxMessageStore` must accept the claim token in both settlement methods.
The tokenless overloads have been removed. Missing, blank or replaced tokens cannot settle a row.
Reactivation compares the dead-letter status and the observed update time before clearing the error
and resetting the retry budget. A stale request cannot replace a new worker's claim.

Use `deliveries(eventIds)` to look up delivery evidence in a transaction. Match the event identifier,
topic and payload key. An absent identifier means no record was found. A store exception means the lookup
failed. Neither proves that delivery failed. The application owns its response to `DEAD_LETTERED`.
Consumers must remain idempotent. For the separate workflow capability see [Workflow](workflow.md).

## Framework tables and database support

Workflow, Inbox and Outbox use `jfoundry-workflow-jdbc`, `jfoundry-inbox-jdbc` and `jfoundry-outbox-jdbc`.
The runtime supplies the business transaction's connection through `JdbcConnectionAccess`. Applications own
schema migrations. The supported production databases are MySQL and PostgreSQL. H2 is for local tests.
Each borrowed connection selects its [JDBC dialect](../persistence/jdbc-dialects.md). Unmatched or ambiguous products fail before the store executes SQL. Inbox also requires a matching atomic insert strategy.

Keep the runtime starters and existing tables during upgrades. Direct users of the old store artifacts
should switch to the corresponding JDBC artifact. Remove framework entity scans, mapper registrations and
custom JPA claim strategies. Implement the application store SPI for custom storage. Add the pagination
plugin explicitly if required by business queries.
