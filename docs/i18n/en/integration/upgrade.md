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
