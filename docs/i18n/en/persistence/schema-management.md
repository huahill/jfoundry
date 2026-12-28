# Database schema management proposal

**Design agreed in principle. Implementation pending.** Based on `main` at `95ef2bb1`.
The configuration, APIs and migration paths below are proposed. Today applications install
SQL templates themselves. Framework upgrades do not run DDL. Deliver the complete capability
in one release. The release number and date are undecided.

## Motivation and ownership

Upgrading from 2.0.0 leaves existing workflow tables without three polling indexes.
Updating the installation template alone cannot help an existing deployment. Missing
uniqueness constraints can be worse, allowing duplicate commands even when startup succeeds.

**JFoundry defines the minimum requirements for correct operation. Operators authorize writes.**
Disabling automatic migration must never bypass validation. This supersedes the single
`NONE / WARN / VALIDATE / MIGRATE` switch.

## Policy

Inspect only active framework-managed stores for Workflow, Outbox, Inbox and command
idempotency. Custom stores must opt in with explicit ownership. Never infer a target from
classpath presence or a default table name. With no applicable stores, open no connections.

Classify each structural requirement independently from the authorization of each migration
step. Always verify actual state. Missing history alone does not imply missing objects.

| Requirement | Examples | Unmet after verification |
| --- | --- | --- |
| `REQUIRED` | Tables, mandatory columns, Inbox or command uniqueness, Outbox claim token | Fail startup before serving traffic or starting workers. Cannot be downgraded |
| `RECOMMENDED` | Workflow polling and recovery indexes | Warn and report continuously. Fail startup in strict mode |
| `OPTIONAL` | Analytics-only index | Record and inform |

| Execution level | `MANUAL` (default) | `AUTO_SAFE` | `AUTO` |
| --- | --- | --- | --- |
| `SAFE` | Skip | Execute | Execute |
| `EXPLICIT` | Skip | Skip | Execute |
| `MANUAL_ONLY` | Skip | Skip | Skip |

Only reviewed steps with satisfied preconditions may execute. A missing required unique
constraint that needs manual intervention blocks all three modes. Strict validation never
grants additional write privileges.

Proposed defaults across runtimes:

```yaml
jfoundry:
  schema:
    migration:
      mode: MANUAL
    validation:
      fail-on-recommended: false
```

Development may opt into `AUTO`. Production can require DBA migration with `MANUAL` and
`fail-on-recommended: true`. Capability overrides may narrow permissions. Reject invalid
settings. Report insufficient metadata access, failed connections and ambiguous targets as
unverified. Never infer absence or attempt repairs from these errors. Fail startup when a
required condition cannot be established.

## First acceptance case

Compare the 2.0.0 workflow schema with the current [workflow installation](../capabilities/workflow.md).
Use the configured store prefix for the default `jfoundry_workflow_task` table.

| Index | Ordered columns | Purpose |
| --- | --- | --- |
| `jfoundry_workflow_task_stage_status` | `stage_id, task_status` | Stage dispatch |
| `jfoundry_workflow_task_status_lease` | `task_status, lease_until` | Lease recovery |
| `jfoundry_workflow_task_status_timeout` | `task_status, timeout_at` | Timeout detection |

Proposed classification for all three is `RECOMMENDED` and `EXPLICIT`. Large index builds
can block writes or exhaust resources. Validate online operations, timeouts, locks and
transaction restrictions per MySQL and PostgreSQL version. Require manual intervention if
online execution is unsafe. Never silently fall back to blocking DDL.

- On a 2.0.0 database, warn by default and fail in strict mode. `AUTO_SAFE` skips the indexes.
  `AUTO` adds only unmet indexes when preconditions allow.
- An equivalent index with another name leaves two to create. Inspect table identity, column
  order, uniqueness, method, predicate, expressions and validity using dialect catalogs where
  needed. A name, column set or prefix alone is insufficient.
- Report conflicting names, invalid indexes and uncertain equivalence. Never overwrite them.
  Repeat startup on a conforming database performs no DDL.
- Verify each index separately. If the second step fails, recognize the first on restart,
  stop dependent steps, preserve evidence and recheck physical state.

## Versions and history

Version each capability independently of Maven. For example, Workflow `V001` describes
2.0.0 and `V002` adds the three indexes. Record a stable ID, capability, version,
introducing release, dialect, requirement, execution level, checksum, prerequisites,
dependencies and verifiable postconditions.

Keep the full `jfoundry/sql/workflow/{mysql,postgresql}/create_workflow.sql` templates.
Place immutable increments such as `V002__add_workflow_task_indexes.sql` in sibling
`migrations/` directories. Follow the same convention for other capabilities and retain
the common Inbox template. Keep resources outside default `db/migration` discovery.

1. For empty databases, full installation and replay from the initial version must converge.
   Do not reapply satisfied increments after a full installation.
2. For existing installations without history, prove a baseline from actual structure.
   Manual mode only reports it and writes no history. Record baselines only when authorized
   and proven. Never stamp ambiguous or partial matches as current.
3. Plan multi-version upgrades in dependency order. Track pending recommendations separately.
   Skipped steps cannot mark a whole version complete or satisfy dependencies.
4. Reinspect on every startup. Record target, step, checksum, execution time and outcome.
   Stop automatic writes on changed checksums or contradictory history. Provide manual
   recovery instructions. Never automatically clean, force-repair history or undo business data.

## Startup, concurrency and safety

1. Run after application migrations and before readiness or workers. Resolve data source,
   catalog, schema, tenant, prefix and enabled stores explicitly. Bound tenant scope and
   apply the same check before first use of a dynamically added tenant.
2. Produce a read-only plan with impact, scripts and manual remedies. Default operation
   needs no DDL grants. Never modify business tables.
3. Use a separately authorized connection and a database lock scoped to shared physical
   objects. Coordinate across replicas, versions and data source aliases. Acquire multiple
   locks in deterministic order with bounded waits. Process-local locking is insufficient.
4. Reinspect history and structure under lock and recompute pending steps. Run only verified,
   bundled dialect scripts. Validate and quote identifiers. Reject arbitrary configured SQL.
   Keep DDL separate from application transactions.
5. Record outcomes and release locks on every path. Reinspect after timeouts or interruption.
   Never write without the lock. Recover nontransactional DDL, crashes and partial execution
   by checking each postcondition before retrying.
6. Verify the final state. Fail startup for unmet requirements. Prefer withholding readiness
   after an indeterminate write or corrupt history until reviewed. Apply strictness when only
   recommendations are demonstrably missing.
7. Use expand and contract across rolling deployments. Verify old and new instances on
   the expanded schema without requiring exact version equality. For renames, add, dual
   write, backfill, switch and retire. Drops, destructive conversions and business data
   repair are manual only, after incompatible instances have drained.

## Operator visibility

Share a report across startup diagnostics, health, metrics and read-only CI checks.
Include capability, logical target, object, impact, script, next action and verification
outcome. Redact credentials, connection strings and business data. Keep recommendations
visible without failing liveness by default. Count missing required and recommended items
and pending steps per capability. Avoid tenant labels. Support strict CI and export a
DBA review plan without write access.

## Implementation choices to validate

- Keep domain and application independent. Consider `jfoundry-schema-jdbc` in infrastructure
  for runtime-neutral inspection, comparison and planning. Store modules own definitions.
- Evaluate optional `jfoundry-schema-flyway` for locking and history. Isolate application
  history, numbering and discovery. Offer independent SQL for Liquibase and DBA workflows.
  Keep migration engines out of default starters. Reject automatic modes without an executor.
- Spring Boot, Quarkus and Helidon MP own configuration, ordering and reporting. Offer an
  explicit entry point for manually assembled JDBC applications. Verify native resources
  and retain the documented Helidon Native JTA/JPA exceptions.
- Prove per-step authorization, baseline adoption, deferred recommendations and crash recovery
  before choosing an engine. Module names, overrides, history and lock naming, and supported
  database versions remain open.
- Update repository rules, maintenance guidance, localized guides and upgrade notes before
  enabling execution. Update the architecture source and generated SVG when boundaries change.

## Resumption and completion

Start with the first unchecked item. Review work independently and ship together.

- [ ] Test every policy combination, unknown state and read-only credentials.
- [ ] Validate all four stores on MySQL and PostgreSQL, including installation parity,
      renamed indexes and target isolation.
- [ ] Verify history, dry runs, execution, lock contention, crash recovery and rolling upgrades.
- [ ] Exercise ordering, startup refusal, workers, health and native consumers on all runtimes.
- [ ] Verify CI and DBA reports, coexistence with application migration tools, default
      dependencies and grants. Complete localized documentation and release acceptance.
