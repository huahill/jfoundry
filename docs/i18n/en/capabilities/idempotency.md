# Command Idempotency And Failure Replay

`jfoundry-idempotency-core` provides explicit application-layer command idempotency and failure-replay
guards for both local transactional writes (**Mode A**) and external remote side-effect writes (**Mode B**).

## Install And Assemble

Align coordinates through `jfoundry-dependencies` and the matching runtime BOM (`jfoundry-spring-boot-dependencies`,
`jfoundry-quarkus-dependencies`, or `jfoundry-helidon-dependencies`):

- Core contracts and `IdempotencyExecutor`: `jfoundry-idempotency-core`
- Runtime-neutral JDBC store sharing the caller's transaction connection: `jfoundry-idempotency-jdbc`
- Spring Boot starters:
  - `jfoundry-idempotency-spring-boot-starter` (core + auto-configuration, bring your own `IdempotencyStore`)
  - `jfoundry-idempotency-jpa-spring-boot-starter` (JDBC store on the JPA transaction connection)
  - `jfoundry-idempotency-mybatis-plus-spring-boot-starter` (JDBC store on the MyBatis-Plus transaction connection)
- Quarkus extension: `jfoundry-idempotency-jpa-quarkus-runtime` (with build-time `jfoundry-idempotency-jpa-quarkus-deployment`)
- Helidon MP adapter: `jfoundry-idempotency-jpa-helidon` (verified on the JVM with JTA/JPA; see upstream Helidon issue #8863 for native limitations)

JFoundry verifies the `<prefix>idempotency_record` table, primary key, and `(scope, idempotency_key)`
unique constraint read-only at startup (`MANUAL` mode by default, requiring no DDL privileges). Copy
the schema template for your database into your application's migration tool, or opt into
`jfoundry-schema-migrator-jdbc` as described in [Framework Schema Management](../persistence/schema-management.md):

- `jfoundry/sql/idempotency/mysql/create_idempotency_record.sql`
- `jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql`

The table enforces a composite unique constraint on `(scope, idempotency_key)`.

## Mode A: Local Transactional Writes

Use `IdempotencyExecutor.executeLocal(...)` or `executeLocalVoid(...)` when the command only writes to
the local database (aggregates, workflow submissions, or Outbox records).

1. Runs inside the active database transaction (`TransactionPropagation.REQUIRED`), sharing the exact
   same JDBC connection with business writes.
2. Atomically claims `(scope, idempotency_key)` with a canonical SHA-256 `CommandFingerprint`.
3. Same key with a different fingerprint throws `IdempotencyConflictException`.
4. An already `COMPLETED` record decodes and returns the persisted lightweight JSON result summary
   without re-executing business logic. Java native serialization is never used.
5. On first execution, business writes and `COMPLETED` settlement commit or roll back atomically together.

```java
CommandFingerprint fingerprint = CommandFingerprint.sha256(
        command.projectId(), command.environmentId(), command.displayName(), command.requestedBy());
IdempotencyRequest request = IdempotencyRequest.of(
        "ci.environment.update", command.idempotencyKey(), fingerprint);

UpdateEnvironmentResult result = idempotency.executeLocal(
        request, UpdateEnvironmentResult.class, () -> updateInternal(command));
```

## Mode B: External Remote Side-Effect Writes

Use `IdempotencyExecutor.executeRemote(...)` or `executeRemoteVoid(...)` when the command invokes an
external HTTP or RPC service. **Never wrap outbound remote calls inside a local database transaction.**

1. **Transaction 1 (`REQUIRES_NEW`)**: atomically records `IN_PROGRESS` with a fencing `claim_token`
   and lease TTL (`lease_expires_at`). Concurrent re-entry while the lease is active throws
   `IdempotencyInProgressException`.
2. **Outside database transactions (`NOT_SUPPORTED`)**: executes the remote side effect.
3. **Transaction 2 (`REQUIRES_NEW`)**: settles the record by fencing token to:
   - `COMPLETED`: stores the lightweight JSON summary for replay.
   - `FAILED_RETRYABLE`: when explicitly confirmed safe to retry (via `RemoteExecutionOptions.retryableIf(...)`
     or `RemoteExecutionResult.retryableFailure(...)`), allowing a subsequent retry with the same key.
   - `OUTCOME_UNKNOWN`: default for timeouts, 5xx responses, unhandled exceptions, or an expired
     `IN_PROGRESS` lease after a crash. Blind automatic replay is refused with
     `IdempotencyOutcomeUnknownException`.

Attach an optional `IdempotencyReconciler` via `RemoteExecutionOptions.reconciler(...)` to verify the
external state outside database transactions and return `ConfirmedCompleted`, `ConfirmedNotExecuted`,
or `StillUnknown`.

## Configuration And Problem Details

Spring Boot binds `jfoundry.idempotency.*` via `@Validated` `IdempotencyProperties` with
`ignoreUnknownFields = false`, Quarkus binds them via SmallRye `@ConfigMapping` (`QuarkusIdempotencyConfig`),
and Helidon MP validates them at startup via `HelidonIdempotencyConfig`. All three runtimes reject
invalid values and unknown or flattened keys under `jfoundry.idempotency.*` fail-fast at startup:

| Property | Default | Constraint |
|---|---|---|
| `jfoundry.schema.table-prefix` | `jfoundry_` | Unified framework table prefix matching `(?:[A-Za-z_][A-Za-z_0-9]{0,29})?` (derives `<prefix>idempotency_record`) |
| `jfoundry.idempotency.default-lease` | `60s` | Positive duration |
| `jfoundry.idempotency.default-retention` | `7d` | Positive duration |

When `jfoundry-web` and the matching runtime web module (`jfoundry-webmvc-spring-boot-starter`,
`jfoundry-web-quarkus-runtime`, or `jfoundry-web-helidon`) are present, idempotency exceptions map to
identical RFC 9457 Problem Details across all three runtimes:

| Exception | HTTP Status | Problem Type | Key Extensions |
|---|---|---|---|
| `IdempotencyConflictException` | `409` | `urn:jfoundry:problem:idempotency-conflict` | `code=idempotency.key-conflict`, `replayable=false` |
| `IdempotencyInProgressException` | `409` | `urn:jfoundry:problem:idempotency-in-progress` | `code=idempotency.in-progress`, `inProgress=true`, `replayable=false` |
| `IdempotencyOutcomeUnknownException` | `409` | `urn:jfoundry:problem:idempotency-outcome-unknown` | `code=idempotency.outcome-unknown`, `replayable=false`, `reconciliationRequired=true` |

Call `idempotency.purgeExpired(batchSize)` from your application's cleanup job to remove expired
`COMPLETED` and `FAILED_RETRYABLE` rows. `IN_PROGRESS` and `OUTCOME_UNKNOWN` rows are never purged
automatically.
