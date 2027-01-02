# Framework Schema Management

JFoundry's JDBC storage capabilities (`workflow`, `outbox`, `inbox`, and `idempotency`) own their
schema contracts in code and ship both full creation templates and immutable incremental migration
scripts. Every supported runtime (Spring Boot, Quarkus, and Helidon MP) runs **read-only schema
verification at startup by default** whenever one or more of these stores are active, so missing
tables, missing constraints, or stale 2.0.0 schemas are surfaced before background workers start
or business traffic arrives.

## Module Split And Boundaries

Schema management is split into two runtime-neutral artifacts plus thin runtime wiring:

- **Read-only inspection, policy, and planning (`jfoundry-schema-jdbc`)**: Included automatically
  by `jfoundry-{workflow,outbox,inbox,idempotency}-jdbc` and the runtime schema adapters
  (`jfoundry-schema-spring-boot-autoconfigure`, `jfoundry-schema-quarkus-runtime`,
  `jfoundry-schema-helidon`). Requires **no DDL privileges** and performs zero writes in the
  default `MANUAL` mode.
- **Optional pure-JDBC migrator (`jfoundry-schema-migrator-jdbc`)**: Explicitly opted into by the
  application only when automatic DDL execution is desired. Default starters and runtime store
  modules never depend on it.

JFoundry never places SQL templates under Flyway's default `db/migration` path and never creates,
alters, or drops business tables.

## Two-Dimensional Policy Model

Every declared schema requirement has a **Necessity**, and every migration step has an
**Authorization** tier:

- **Requirement necessity**:
  - `REQUIRED`: Tables, columns, primary keys, and uniqueness constraints required for correctness.
    Missing, conflicting, or unreadable `REQUIRED` items **always fail startup** — no configuration
    switch can bypass them.
  - `RECOMMENDED`: Operational indexes (such as the Workflow `V002` task dispatch/lease/timeout
    indexes). Missing items log a persistent `WARN` by default, or fail startup when
    `jfoundry.schema.validation.fail-on-recommended=true`.
  - `OPTIONAL`: Advisory items that never fail startup.
- **Migration authorization**:
  - `SAFE`: Creating a new framework table or an equivalent non-disruptive initial object.
  - `EXPLICIT`: Online schema changes on existing tables (for example, adding the Workflow `V002`
    indexes online on MySQL 8.0+ or PostgreSQL 14+).
  - `MANUAL_ONLY`: Structural alterations or constraint changes that require DBA review and are
    never executed automatically by JFoundry.

Migration modes control which steps may execute automatically when `jfoundry-schema-migrator-jdbc`
is present:

| Mode | Automatic execution | Default behavior |
|---|---|---|
| `MANUAL` (default) | None (strictly read-only) | Inspects existing database metadata, renders actionable findings and DBA SQL plan, blocks startup on `REQUIRED` failures (and on `RECOMMENDED` when `fail-on-recommended=true`). |
| `AUTO_SAFE` | `SAFE` steps only | Applies initial framework table creation safely; defers `EXPLICIT` and `MANUAL_ONLY` steps. |
| `AUTO` | `SAFE` and `EXPLICIT` steps | Applies both initial creation and supported online DDL changes; `MANUAL_ONLY` steps remain deferred for DBA review. |

Per-capability overrides under `jfoundry.schema.capabilities.<capability>.*` can only **tighten**
the global policy (for example, narrowing `AUTO` to `MANUAL` or enabling `fail-on-recommended=true`
for one capability). Widening beyond the global policy fails startup immediately.

## Unified Table Prefix

All framework JDBC storage capabilities (`workflow`, `outbox`, `inbox`, `idempotency`, and
`schema_history`) share a single `jfoundry.schema.table-prefix` configuration property (default
`jfoundry_`) so framework tables cannot drift onto different prefixes in the same application.
Per-capability `table-prefix` keys (`jfoundry.{workflow,outbox,inbox,idempotency}.table-prefix`)
are not supported and fail startup.

Valid prefixes match `(?:[A-Za-z_][A-Za-z_0-9]{0,29})?` (empty string or an ASCII identifier of at
most 30 characters). Every framework store and migrator history table derives its physical tables
from this prefix (for example, `<prefix>outbox_message`, `<prefix>inbox_message`,
`<prefix>idempotency_record`, `<prefix>workflow*`, and `<prefix>schema_history`).

## Online DDL Baseline, Locking, And Coexistence

Automatic migration execution (`jfoundry-schema-migrator-jdbc`) supports only:

- **MySQL 8.0+** (InnoDB online index creation with `ALGORITHM=INPLACE, LOCK=NONE`)
- **PostgreSQL 14+** (non-transactional `CREATE INDEX CONCURRENTLY` followed by
  `pg_index.indisvalid` verification)

Unsupported database versions or dialects (including H2) never silently downgrade to blocking DDL;
their steps are deferred or blocked for manual execution.

During automatic migration, `JdbcSchemaMigrator`:

1. Acquires a database-level advisory lock scoped to the database namespace and prefix
   (`pg_advisory_lock` on PostgreSQL, `GET_LOCK` on MySQL) with a bounded lock timeout.
2. Re-inspects live database metadata inside the lock and recomputes the plan so concurrent
   application instances never execute the same step twice.
3. Validates checksums against `<prefix>schema_history` and rejects script drift.
4. Executes each step on a dedicated connection, verifies step postconditions, records history, and
   runs a final read-only inspection before allowing the runtime to start background workers.

Framework migrations coexist safely with application-owned Flyway, Liquibase, or DBA-managed SQL:
schema inspection verifies structural equivalence (columns, primary keys, unique constraints, and
valid indexes) rather than assuming framework-owned history rows exist.

## Configuration Properties

Spring Boot (`SchemaProperties`), Quarkus (`QuarkusSchemaConfig`), and Helidon MP
(`HelidonSchemaConfig`) share the same configuration surface and fail fast on invalid or unknown
keys:

| Property | Default | Description |
|---|---|---|
| `jfoundry.schema.table-prefix` | `jfoundry_` | Unified SQL table prefix for all framework tables (`<prefix>workflow*`, `<prefix>outbox_message`, `<prefix>inbox_message`, `<prefix>idempotency_record`, `<prefix>schema_history`). |
| `jfoundry.schema.migration.mode` | `MANUAL` | Global migration mode: `MANUAL`, `AUTO_SAFE`, or `AUTO`. |
| `jfoundry.schema.validation.fail-on-recommended` | `false` | Fail startup when `RECOMMENDED` requirements are missing. |
| `jfoundry.schema.lock-timeout` | `30s` | Maximum time to wait for the database migration advisory lock. |
| `jfoundry.schema.statement-timeout` | `120s` | Maximum execution time per DDL statement during authorized migration. |
| `jfoundry.schema.capabilities.<cap>.migration.mode` | Global mode | Per-capability override (`workflow`, `outbox`, `inbox`, `idempotency`); tightening only. |
| `jfoundry.schema.capabilities.<cap>.validation.fail-on-recommended` | Global setting | Per-capability strictness override; tightening only. |

In Spring Boot, `SchemaAutoConfiguration` orders verification after `DataSource`, Flyway, Liquibase,
and Spring SQL initialization (`@DependsOnDatabaseInitialization`), and before Workflow and Outbox
background workers start. When Spring Boot Health (`spring-boot-health`) or Micrometer
(`micrometer-core`) is present, it also registers a `jfoundrySchema` `HealthIndicator` and
low-cardinality gauges (`jfoundry.schema.status` and `jfoundry.schema.findings`).

In Quarkus and Helidon MP, adding any JPA store module (`jfoundry-{workflow,outbox,inbox,idempotency}-jpa-*`)
automatically activates startup verification and exposes `SchemaStatusRegistry` for programmatic
inspection.

## CI Read-Only Check And DBA Plan Export

Applications and release pipelines can inspect a live database without DDL privileges and render a
human-readable report, JSON report, or DBA-reviewable SQL script using the runtime-neutral Java API:

```java
SchemaManager manager = new SchemaManager();
SchemaManager.ExecutionOutcome outcome = manager.run(
        dataSource,
        SchemaTarget.of(SchemaCapabilities.WORKFLOW, "jfoundry_"),
        WorkflowSchemaContract.definition(),
        SchemaPolicy.defaults(),
        null);

String textReport = SchemaReportRenderer.renderText(
        outcome.report(), outcome.plan(), outcome.verification());
String jsonReport = SchemaReportRenderer.renderJson(
        outcome.report(), outcome.plan(), outcome.verification());
String dbaSql = SchemaReportRenderer.renderDbaSql(
        outcome.report(), outcome.plan());
```

Copyable full creation templates and immutable incremental migration scripts are uniformly packaged
in each capability's `jfoundry-{workflow,outbox,inbox,idempotency}-jdbc` JAR under
`jfoundry/sql/{capability}/{database}/` (and `migrations/` subdirectories such as
`jfoundry/sql/workflow/{mysql,postgresql}/migrations/V002__add_workflow_task_indexes.sql`).
