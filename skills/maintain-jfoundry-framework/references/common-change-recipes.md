# Common Change Recipes

## Add A Broker Adapter

1. Add the sender adapter in the matching runtime integration.
2. Implement `MessageSender`; do not change Outbox core for broker-specific details.
3. Add Spring Boot auto-configuration in the matching capability-specific module under `jfoundry-runtime/jfoundry-spring/autoconfigure` if conditional bean wiring is needed.
4. Add `jfoundry-messaging-<broker>-spring-boot-starter`.
5. Update BOM dependency management.
6. Add adapter unit tests and auto-configuration tests.
7. Add integration verification only if a real broker behavior must be proven.

## Add A Persistence Adapter

1. Keep domain/application contracts unchanged unless the abstraction is insufficient.
2. Place business repository adapters and transaction-bound JDBC connection access under `jfoundry-integrations`. Reuse the capability JDBC stores. Keep ordered limits and single-table locks in `JdbcDialect` and duplicate-safe Inbox inserts in `InboxInsertStrategy`. Run the [JDBC contracts](../../../docs/i18n/en/persistence/jdbc-dialects.md) on each target database.
3. Keep runtime-specific wiring out of the adapter.
4. Add Spring Boot auto-configuration only in a capability-specific module under `jfoundry-runtime/jfoundry-spring/autoconfigure`.
5. Add a dedicated starter when users should opt in explicitly.
6. Add persistence tests, copyable full/incremental SQL templates, and framework schema contract declarations where applicable. Never auto-create or modify business tables and never place framework SQL under `db/migration`; automatic framework-table DDL runs only when explicitly authorized via `jfoundry.schema.migration.mode` with the optional migrator present.
7. In the Jakarta Persistence adapters, read and query through `JpaEntityAccess` instead of calling `find`, `createQuery`, or `createNativeQuery` on `EntityManager`. The infrastructure modules compile against the Foundation-managed Persistence 3.x API while the Quarkus platform provides 4.0, which declares those operations on `EntityHandler`; a direct call passes every JVM test and fails only in the Quarkus Native Image stage.

## Change Outbox Or Inbox State Behavior

1. Start from core state model and service tests in `jfoundry-application`.
2. Preserve atomic claim, retry, terminal state, and idempotency semantics unless the change explicitly revises them.
3. Update MyBatis store tests when persistence behavior changes.
4. Update Spring dispatcher/recovery/cleanup tests when scheduling or transaction behavior changes.
5. Update docs and compatibility notes when table schema, state names, or configuration properties change.

## Change Hot-Path JDBC Store Queries

Apply this checklist when modifying queries in `jfoundry-workflow-jdbc`, `jfoundry-outbox-jdbc`, `jfoundry-inbox-jdbc`, or `jfoundry-idempotency-jdbc`:

1. Avoid redundant multi-table joins when parent identifiers are already loaded in memory; issue chunked single-table `WHERE parent_id IN (?, ...)` index range queries so stale InnoDB statistics cannot flip the driving table into a full scan.
2. Restrict hot-path joins to primary-key-driven `const` / `eq_ref` lookups (for example `WHERE t.id = ? JOIN ...`).
3. Never add an unindexed SQL `ORDER BY` on a table with `TEXT`, `LONGTEXT`, or `BLOB` columns; sort small per-aggregate lists in Java memory instead of risking MySQL temporary-table/filesort spills.
4. Keep per-step lease or status checks single-query and projection-narrow; do not reload full multi-table snapshots.
5. Never pass `TransactionOptions.readOnly(true)` on shared `WorkflowEngine` / application-core read paths that execute under JTA (`JtaTransactionRunner` in Quarkus and Helidon rejects read-only transactions).
6. When adding or optimizing a `WorkflowStore` (or other store) method, forward it in both `MicrometerJFoundryObservability` (plus its AOP advisor/interceptor when applicable) and `OpenTelemetryJFoundryObservability` so decorators do not silently fall back to heavier default methods.
7. Add focused SQL-shape and statement-count regression tests in the store's unit test suite (for example asserting zero `JOIN` / zero unindexed `ORDER BY` and bounded prepared-statement counts).

## Add Or Change Spring Boot Auto-Configuration

1. Put auto-configuration classes in a capability-specific module under `jfoundry-runtime/jfoundry-spring/autoconfigure`.
2. Use `@AutoConfiguration` and `@Bean`; do not use component scanning for auto-configuration.
3. Add conditional tests covering present/missing dependencies and user-provided beans.
4. Keep adapter modules free of `AutoConfiguration.imports`.
5. Update the relevant starter if users need a dependency entry point.

## Add An ArchUnit Rule

1. Put reusable rules in `jfoundry-testing/jfoundry-test-support`.
2. Decide whether the rule belongs in a primary entrypoint such as `JFoundryRules.hexagonalStrict()` or should remain opt-in.
3. Route option-dependent architectural-unit checks through the matching `JFoundryRules` options overload and guards. Caller scope applies only to unit boundaries; role rules retain fresh defaults over the whole analysis scope. Cross-unit calls must satisfy both checks.
4. Add positive and negative fixtures.
5. Add self-tests proving the rule fails for invalid fixtures and passes for valid fixtures.
6. Update `../../../docs/i18n/en/framework/archunit-rules.md` and the matching localized page when the public rule behavior changes.

## Change A Starter

1. Check whether the capability should remain explicit.
2. Update only POM dependencies.
3. Keep Java behavior in runtime, auto-configuration, or adapter modules.
4. Update BOMs if new artifacts or versions are introduced.
5. Run Maven validation or module tests with `-am`.
6. Update README or business onboarding docs when starter guidance changes.

## Add Or Change Spring Runtime Integration

1. Put Spring Framework-specific runtime behavior under `jfoundry-runtime/jfoundry-spring/runtime/<module>`.
2. Keep the framework-neutral contract in `jfoundry-application` or `jfoundry-infrastructure` as appropriate.
3. Put conditional bean wiring and configuration properties in the matching capability-specific module under `jfoundry-runtime/jfoundry-spring/autoconfigure`.
4. Add or update a Spring Boot starter only when users need an explicit dependency entry point.
5. Add runtime adapter tests and auto-configuration condition tests.

## Add JSpecify Nullness

1. Keep Domain, Application, persistence, and request-correlation packages `@NullMarked`. Do not blanket-mark runtime assembly, auto-configuration, deployment processors, or integration tests.
2. Inherit `org.jspecify:jspecify` from the Domain, Application, Infrastructure, or Architecture aggregator when the module sits there. Add it only to a runtime module that itself exposes a nullable public contract.
3. Annotate supported `null` API positions with `@Nullable`. Keep existing `Optional` return types for "absent result" lookups such as `RequestCorrelationId.parse`; do not replace those with `null`.
4. Use `@NullUnmarked` only for staged lifecycle types such as `InboxMessage`, `OutboxMessage`, and JPA/MyBatis mapping objects.
5. Add a focused `JSpecifyNullnessTest` when introducing a new public nullable contract.
6. Update `docs/i18n/en/framework/framework-boundaries.md` and the matching Chinese page when the nullness policy itself changes.
