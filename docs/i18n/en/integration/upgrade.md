# Upgrade guide

Review the [changelog](../../../../CHANGELOG.md) between your installed and target versions.
For earlier releases, see [GitHub Releases](https://github.com/huahill/jfoundry/releases).
Set `${jfoundry.version}` once for the framework BOM and runtime BOM. Rebuild all modules together.
Choose the sections below that match your dependencies.

## Domain and test dependencies

- Replace the former `jfoundry-domain` JAR with `jfoundry-domain-core`. The old coordinate now names an aggregator POM.
- Add `jfoundry-statemachine-core` for direct state machine use. Only applications adopting
  [workflow](../capabilities/workflow.md) need to install the workflow tables.
- Replace `jfoundry-architecture-test` with `jfoundry-test-support` in test scope. Keep existing imports.

## Architecture annotations

Replace the 16 JFoundry aliases with native jMolecules annotations.

1. Replace `io.huahill.jfoundry.architecture.` with `org.jmolecules.architecture.` in Java imports
   and fully qualified annotations. Package tails, simple names, targets, retention, and CQRS
   attributes are unchanged.
2. Replace the removed dependencies with the corresponding native artifact:

| Removed artifact | Replacement |
|---|---|
| `io.github.huahill:jfoundry-hexagonal` | `org.jmolecules:jmolecules-hexagonal-architecture` |
| `io.github.huahill:jfoundry-onion` | `org.jmolecules:jmolecules-onion-architecture` |
| `io.github.huahill:jfoundry-cqrs` | `org.jmolecules:jmolecules-cqrs-architecture` |

The JFoundry BOM chain manages the replacement versions. Core modules already bring in the native
Onion annotations, so consumers need no extra Onion dependency when it is already available.
Hexagonal and CQRS remain explicit project choices. Unit annotations such as `@Hexagon`, `@Onion`,
and `@Module` remain native jMolecules annotations.

The public rule
`FrameworkModuleRules.framework_should_use_jmolecules_architecture_annotations_internally`
is removed because there are no wrapper annotations to keep out of framework internals. Remove
any explicit field reference. Existing rule entry points continue recognizing native annotations.

See [architecture styles](../framework/architecture-styles.md) and
[architecture rules](../framework/archunit-rules.md) for current usage.

## Inbox, Outbox and JDBC

Keep your runtime starters and existing tables. For direct dependencies, replace
`jfoundry-inbox-jpa` or `jfoundry-inbox-mybatis-plus` with `jfoundry-inbox-jdbc`.
Replace `jfoundry-outbox-jpa` or `jfoundry-outbox-mybatis-plus` with `jfoundry-outbox-jdbc`.
Remove framework entity scans, mapper registrations and custom JPA claim strategies.
Register pagination explicitly if business queries require it.

- Custom `OutboxMessageStore` implementations must implement `deliveries(eventIds)` and atomically
  check both the current claim token and `DISPATCHING` when settling a delivery. Update callers of
  the removed tokenless methods. Test stale claims, retries and rollback against your database.
- Recompile direct `JdbcDialect` users. Replace enum switches and SQL suffixes as shown in the
  [dialect guide](../persistence/jdbc-dialects.md). Custom Inbox dialects also need an
  `InboxInsertStrategy`. See [reliable messaging](../capabilities/reliable-messaging.md).

## Quarkus JPA repositories

Quarkus uses Jakarta Persistence 4.0, which
declares `find`, `createQuery`, and `createNativeQuery` on `EntityHandler` instead of `EntityManager`.
A Quarkus `JpaAggregateRepository` subclass must receive the CDI `JpaEntityAccess` bean and pass it to
the constructor that accepts `JpaEntityAccess`:

```java
@Singleton
public final class OrderRepository
        extends JpaAggregateRepository<Order, OrderId, OrderEntity, String> {

    public OrderRepository(EntityManager entityManager, JpaEntityAccess entityAccess) {
        super(entityManager, entityAccess, OrderEntity.class, new OrderMapper());
    }
}
```

A repository built with the `EntityManager`-only constructor still runs on the JVM, but Native Image
analysis cannot resolve those calls and the native build fails. Spring Boot and Helidon repository
assembly is unchanged.

## Outbox Table Rename And Unified Framework Table Prefix

1. **Rename the Outbox table**: the JDBC Outbox logical table is renamed from `outbox_event` to
   `outbox_message` (default physical table `jfoundry_outbox_message`), matching `OutboxMessage`
   and `jfoundry_inbox_message`.
   - Rename existing Outbox tables from `<prefix>outbox_event` to `<prefix>outbox_message` in your
     application migration before starting the upgraded application.
   - Update SQL template references from
     `jfoundry/sql/outbox/{mysql,postgresql}/create_outbox_event.sql` to
     `jfoundry/sql/outbox/{mysql,postgresql}/create_outbox_message.sql`.
   - Update custom queries or tests referencing `jfoundry_outbox_event` or schema requirement
     `outbox.table.outbox_event` (`outbox.table.outbox_message`).
2. **Consolidate table-prefix configuration to `jfoundry.schema.table-prefix`**: per-capability
   prefix properties (`jfoundry.workflow.table-prefix`, `jfoundry.outbox.table-prefix`,
   `jfoundry.inbox.table-prefix`, `jfoundry.idempotency.table-prefix`) have been removed across
   Spring Boot, Quarkus, and Helidon MP so all framework tables share one prefix.
   - Replace any per-capability `table-prefix` settings with a single
     `jfoundry.schema.table-prefix` property (default `jfoundry_`).
   - If different capabilities previously used different prefixes in the same database, align all
     framework tables to the single shared prefix before upgrading.

## Unified Table Prefix And Startup Schema Verification

All four JDBC storage capabilities (`workflow`, `outbox`, `inbox`, and `idempotency`) derive
their physical table names from the unified `jfoundry.schema.table-prefix` property (default
`jfoundry_`) and run read-only startup schema verification by default:

1. **Replace removed `table-name` / per-capability `table-prefix` configuration**:
   - Replace `jfoundry.outbox.table-name`, `jfoundry.idempotency.table-name`, and any per-capability
     `jfoundry.{workflow,outbox,inbox,idempotency}.table-prefix` keys with
     `jfoundry.schema.table-prefix` (physical tables `<prefix>workflow*`,
     `<prefix>outbox_message`, `<prefix>inbox_message`, `<prefix>idempotency_record`, and
     `<prefix>schema_history`).
   - If you previously used an arbitrary table name that does not follow `<prefix><suffix>`, rename
     the table in your migration or align the prefix before upgrading.
2. **Update direct JDBC store constructors**:
   - `JdbcOutboxMessageStore` and `JdbcIdempotencyStore` now accept a `tablePrefix` instead of a
     full table name (for example, `new JdbcOutboxMessageStore(access, "app_")`).
3. **Verify existing tables before startup**:
   - In the default `MANUAL` mode, startup fails immediately when any active store's `REQUIRED`
     tables, columns, primary keys, or unique constraints are missing. No DDL privileges are needed.
   - Databases upgraded from 2.0.0 with `jfoundry_workflow_task` missing the three `V002` task
     indexes still start with a persistent `WARN` unless
     `jfoundry.schema.validation.fail-on-recommended=true` is enabled. Apply
     `jfoundry/sql/workflow/{mysql,postgresql}/migrations/V002__add_workflow_task_indexes.sql`
     through your migration tool or opt into `jfoundry-schema-migrator-jdbc` as described in
     [Framework Schema Management](../persistence/schema-management.md).
