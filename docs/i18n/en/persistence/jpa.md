# JPA Implementation

This implementation satisfies the [aggregate persistence](../capabilities/aggregate-persistence.md)
and [reliable messaging](../capabilities/reliable-messaging.md) contracts using Jakarta Persistence.

## Aggregate Persistence

The supported default is one JPA-managed entity graph for one aggregate. `JpaAggregateRepository`
loads that graph through `JpaEntityAccess`, tracks the managed root, applies aggregate changes to
the same graph, and flushes before reporting success. It never calls `merge`; load, domain behavior,
and `modify(...)` must remain in one transaction and persistence context.

`JpaAggregateMapper` creates and restores the entity graph, converts IDs, and synchronizes current
aggregate state to the managed graph. It does not provide generic manual synchronization across
multiple tables or entity graphs.

For optimistic concurrency, put `@Version` on the entity-graph root and ensure every graph mutation
changes a persistent root attribute. Child-only changes do not participate merely because the root
has `@Version`; the mapper may explicitly touch the root while applying a child change. A concurrent
root update is reported as `ConflictException` at repository flush.

Use `jfoundry-persistence-jpa-spring-boot-starter` for JPA business runtime assembly. It does not add Outbox or
Inbox stores.

For Quarkus, add `jfoundry-transaction-quarkus-runtime`, `jfoundry-persistence-quarkus-runtime`,
`jfoundry-persistence-jpa`,
`jfoundry-persistence-jpa-quarkus-runtime`, Quarkus Hibernate ORM, and the selected datasource
extension. A CDI-managed `JpaAggregateRepository` receives its
transaction-scoped `AggregatePersistenceContext` from the jfoundry Quarkus extension. Use
`TransactionRunner` as the transaction boundary; do not create or set the context in business code.
The JPA Quarkus capability translates known Hibernate availability failures and can be replaced with
an application CDI `PersistenceFailureTranslator`.
See [Quarkus](../runtimes/quarkus.md) for the runtime assembly requirements.

For Helidon MP, add `jfoundry-persistence-jpa-helidon`, then configure the application's
Helidon CDI JPA/Hibernate integration, datasource, and persistence unit. This artifact brings in
`jfoundry-persistence-jpa` and `jfoundry-persistence-helidon`; the latter supplies the
transaction-bound persistence context, while the Helidon JPA artifact adds the recognized Hibernate
availability-failure translation. See [Helidon MP](../runtimes/helidon.md) for its explicit dependency composition and Native Image
limitations.

### Direct JPA Or Hibernate Assembly

The JPA adapter is runtime-neutral, not a turnkey raw-Hibernate bootstrap. Outside Spring Boot and
the supported Quarkus and Helidon assembly, the application creates the `EntityManagerFactory`, starts and
completes each transaction, registers the aggregate entities with its persistence
unit, and supplies a transaction-scoped `AggregatePersistenceContext` to `JpaAggregateRepository`.
The repository must be used only inside that persistence context and transaction.

The JPA adapters read and query through the `JpaEntityAccess` interface instead of calling
`EntityManager` directly. Jakarta Persistence 4.0 moved `find`, `createQuery`, and
`createNativeQuery` from `EntityManager` to its new `EntityHandler` superinterface.
`jfoundry-persistence-jpa` is compiled against Persistence 3.x and ships
`EntityManagerJpaEntityAccess`, whose bytecode names `EntityManager`. The JVM resolves those calls on
4.0 through the superinterface, but native-image analysis does not. When assembling against
Persistence 4.0, pass a `JpaEntityAccess` compiled against 4.0 to the `JpaAggregateRepository` constructors that accept it. The constructors
without a `JpaEntityAccess` use `EntityManagerJpaEntityAccess`. Write-side operations such as
`persist` stay on the supplied `EntityManager`.

## Outbox And Inbox Stores

Select `jfoundry-outbox-jpa-spring-boot-starter` or `jfoundry-inbox-jpa-spring-boot-starter` explicitly.
[Quarkus](../runtimes/quarkus.md) uses `jfoundry-outbox-jpa-quarkus-runtime` or `jfoundry-inbox-jpa-quarkus-runtime`.
[Helidon MP](../runtimes/helidon.md) uses `jfoundry-outbox-jpa-helidon` or `jfoundry-inbox-jpa-helidon`.
`JpaConnectionAccess` uses `EntityManager.callWithConnection` to share the current transaction. The stores
do not register JPA entities or clear the business persistence context. See [reliable messaging](../capabilities/reliable-messaging.md)
for schemas, supported databases and transaction boundaries.
