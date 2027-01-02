# Changelog

This file records notable changes to JFoundry. It follows
[Keep a Changelog 2.0.0](https://keepachangelog.com/en/2.0.0/) and
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

For older versions, see [GitHub Releases](https://github.com/huahill/jfoundry/releases).

## [Unreleased]

## [2.1.1] - 2027-01-02

### Removed

- **Breaking:** Remove per-capability `table-prefix` properties
  (`jfoundry.workflow.table-prefix`, `jfoundry.outbox.table-prefix`,
  `jfoundry.inbox.table-prefix`, `jfoundry.idempotency.table-prefix`) and the
  single-property Spring Boot classes `JfoundryOutboxProperties` and
  `InboxProperties`. Configure the single unified `jfoundry.schema.table-prefix`
  property (default `jfoundry_`) across Spring Boot, Quarkus, and Helidon MP so
  all framework tables share one prefix. See the
  [upgrade guide](docs/i18n/en/integration/upgrade.md).

### Changed

- **Breaking:** Rename the JDBC Outbox logical table from `outbox_event` to `outbox_message`
  (default physical table `jfoundry_outbox_message`, schema requirement `outbox.table.outbox_message`,
  and SQL templates `jfoundry/sql/outbox/{mysql,postgresql}/create_outbox_message.sql`) to match
  `OutboxMessage` and `jfoundry_inbox_message`. See the
  [upgrade guide](docs/i18n/en/integration/upgrade.md).
- Wire `jfoundry.schema.table-prefix` into all four framework JDBC stores
  (`Workflow`, `Outbox`, `Inbox`, and `Idempotency`) across Spring Boot, Quarkus,
  and Helidon MP so configuring the unified prefix takes effect consistently.
- Package all framework SQL templates uniformly in the JDBC infrastructure
  modules (`jfoundry-outbox-jdbc`, `jfoundry-inbox-jdbc`,
  `jfoundry-idempotency-jdbc`, and `jfoundry-workflow-jdbc`) instead of
  splitting them between `jfoundry-application` and `jfoundry-infrastructure`.

## [2.1.0] - 2026-12-30

### Removed

- **Breaking:** Remove `jfoundry.outbox.table-name`, `jfoundry.idempotency.table-name`,
  and the full-table-name constructors on `JdbcOutboxMessageStore` and
  `JdbcIdempotencyStore`. Configure the unified `table-prefix` property
  (`jfoundry.{workflow,outbox,inbox,idempotency}.table-prefix`, default `jfoundry_`)
  instead. See the [upgrade guide](docs/i18n/en/integration/upgrade.md).

### Changed

- Scope pull-request runtime middleware and Native Image CI jobs to the affected
  runtime and capability modules while keeping full matrix verification on `main`
  pushes and manual dispatches, and run `Maven 4 compatibility` in parallel with
  `Package artifacts`.
- The JDBC workflow store batches writes for stages, tasks, attempts and events,
  persists only changed stage, task and attempt rows on updates, uses
  `FOR UPDATE SKIP LOCKED` when claiming or recovering workflows on MySQL and
  PostgreSQL, evaluates dispatchable candidates in a single-pass grouped query
  without correlated subqueries, and separates dispatchable workflow candidate
  scans from expired lease/deadline recovery.
- Workflow SQL templates include task status, lease and timeout indexes to avoid
  full-table task scans during worker polling.
- The JDBC Outbox store claims batches with a single batch `UPDATE` (with
  cursor fallback on contention), and Outbox maintenance commits each terminal
  cleanup batch in its own short transaction.
- The JDBC Idempotency store deletes expired records in a single batch `DELETE`
  statement per call instead of one statement per row.

### Fixed

- `WebRestClientAutoConfiguration` (`jfoundryWebRestClientCustomizer`) now
  applies only outbound HTTP diagnostic logging to Spring Boot-managed
  `RestClient.Builder` beans instead of pre-registering
  `HttpResponseErrorHandler` ahead of downstream `defaultStatusHandler(...)`
  registrations (such as `@ImportHttpServices` group configurers), preserving
  opt-in `RestClientSupport.configure(builder)` semantics without shadowing
  client-specific HTTP error handlers.
- `WorkflowReader` loads `workflow_task` and `workflow_task_attempt` directly
  via chunked `stage_id IN (...)` and `task_id IN (...)` index range scans
  using the already-loaded stage and task identifiers instead of multi-table
  joins back through `workflow_stage`, preventing MySQL 8 optimizer
  driving-table flips into full scans when InnoDB table statistics lag.
- `WorkflowReader` sorts workflow stages, tasks, and task attempts in memory
  instead of issuing SQL `ORDER BY` clauses on tables with `LONGTEXT` columns,
  eliminating MySQL temporary-table and on-disk filesort spills during workflow
  reads.
- `WorkflowEngine` verifies task leases via a single lightweight
  `WorkflowStore.requireCurrent(...)` query instead of reloading all five
  workflow tables on every step execution, and avoids opening a nested
  `REQUIRES_NEW` transaction for the initial `LOCAL` step lease check; both
  Micrometer and OpenTelemetry `WorkflowStore` decorators forward the method.
- `JdbcWorkflowStore.candidates()` replaces the full-table 3-table
  `JOIN ... GROUP BY ... HAVING` aggregation with index-backed `EXISTS` /
  `NOT EXISTS` predicates so candidate scans short-circuit at `LIMIT` instead
  of materializing temporary tables across all active workflows.
- `WorkflowRuntime` chains consecutive immediately ready tasks of the same
  workflow on the active worker slot (up to 16 steps) without returning to the
  single-threaded `candidates()` scanner between sequential steps, removing the
  scanner throughput ceiling while preserving concurrent parallel-branch
  dispatch.
- Workflow submissions generate monotonic RFC 9562 UUIDv7 identifiers and
  `WorkflowRuntime` dispatches oldest claimable workflows first in FIFO order
  (paging past currently claimed workflows within the tick), eliminating
  lexicographical starvation without interleaving multi-step workflows into
  lock-step latency inflation.
- `BaseDomainEvent`, Outbox fallback event IDs, Inbox records, Idempotency
  records, and Workflow tables generate time-ordered UUIDv7 primary keys via
  `UuidV7` to improve database B-tree insert locality while keeping random
  UUIDv4 for lease fencing tokens.
- Workflow workers assign distinct candidate workflows per slot during runtime
  ticks instead of dispatching all idle slots against the same candidate list,
  eliminating thundering-herd row-lock contention on active workflows.

### Added

- Add read-only workflow query APIs (`waitingExternalTasks`, `findExternalTask`,
  `findTaskCheckpoint`, `openWork`) on `WorkflowStore`, `WorkflowEngine`, and
  `JdbcWorkflowStore` so consumers can poll external asynchronous tasks, inspect
  checkpoints, and observe open work counts without querying framework workflow
  tables directly.
- Runtime-neutral framework schema inspection, policy, and planning
  (`jfoundry-schema-jdbc`) with automatic read-only startup verification across
  Spring Boot, Quarkus, and Helidon MP (`MANUAL` mode by default, requiring no
  DDL privileges), unified `table-prefix` configuration across Workflow, Outbox,
  Inbox, and Idempotency, immutable Workflow `V002` online task-index migration
  scripts, text/JSON/DBA-SQL plan rendering (`SchemaReportRenderer`), Spring
  Boot `HealthIndicator` and Micrometer gauges, and an optional pure-JDBC
  migrator (`jfoundry-schema-migrator-jdbc`) with advisory locking and
  `<prefix>schema_history` for MySQL 8.0+ and PostgreSQL 14+.
- Add `io.huahill.jfoundry.domain.identifier.UuidV7` in `jfoundry-domain-core`
  for generating monotonic RFC 9562 UUIDv7 identifiers (system UTC or explicit
  `Clock`) and extracting embedded timestamps.
- Spring Boot, Quarkus and Helidon MP validate workflow settings at startup.
- Command idempotency supports replay within a local transaction and guards
  remote side effects against automatic retries when the outcome is unknown.
- Workflow store operations and JDBC data sources support observation. With
  Micrometer Tracing, asynchronous workflow tasks can follow the submitting trace.

## [2.0.0] - 2026-12-22

See the [upgrade guide](https://github.com/huahill/jfoundry/blob/v2.0.0/docs/i18n/en/integration/upgrade.md)
for dependency replacements and migration examples.

### Removed

- **Breaking:** Direct Inbox and Outbox users should replace the JPA and
  MyBatis-Plus stores with the JDBC stores. Existing tables can stay in place.
- **Breaking:** Replace JFoundry architecture annotation aliases with native
  jMolecules annotations and their corresponding dependencies.

### Changed

- **Breaking:** Use `jfoundry-domain-core` for domain primitives and
  `jfoundry-test-support` for architecture tests.
- **Breaking:** JDBC stores resolve dialects per connection. Update direct
  dialect usage and custom Inbox dialects before upgrading.
- **Breaking:** Custom Outbox stores must implement batch delivery lookup
  and check the current claim token when settling deliveries.
- **Breaking:** Quarkus 4 uses Jakarta Persistence 4. Pass `JpaEntityAccess`
  to `JpaAggregateRepository` subclasses.

### Fixed

- Spring defers event coordinator resolution during ahead-of-time processing.
- Inbound architecture rules reject non-contract types while allowing eligible
  domain values from the same unit.

### Added

- Specification-based state machines and an embedded workflow engine support
  guarded transitions, leased tasks and asynchronous waits.
- Architecture checks can target individual units and parameterized Hexagonal
  Architecture structures.

[Unreleased]: https://github.com/huahill/jfoundry/compare/v2.1.1...main
[2.1.1]: https://github.com/huahill/jfoundry/compare/v2.1.0...v2.1.1
[2.1.0]: https://github.com/huahill/jfoundry/compare/v2.0.0...v2.1.0
[2.0.0]: https://github.com/huahill/jfoundry/compare/v1.8.0...v2.0.0
