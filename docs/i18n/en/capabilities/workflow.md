# Embedded workflow engine

## Install and assemble

Align all workflow modules through the JFoundry BOM. Replace the former `jfoundry-domain` JAR with `jfoundry-domain-core`.
Add `jfoundry-statemachine-core` for direct state machine use. `jfoundry-workflow-core` contains the
domain model and `jfoundry-workflow-engine` runs it. Use `jfoundry-workflow-jdbc` with the current transaction connection. Install the five tables from
`jfoundry/sql/workflow/{mysql,postgresql}/create_workflow.sql` through your migration tool.
For databases upgraded from 2.0.0 without the task dispatch/lease/timeout indexes, apply the
immutable incremental script under `jfoundry/sql/workflow/{mysql,postgresql}/migrations/V002__add_workflow_task_indexes.sql`
or opt into online migration as described in [Framework Schema Management](../persistence/schema-management.md).
The service owns its schema. The default table prefix is `jfoundry_`. Startup verification runs read-only
before the workflow worker begins polling.

Spring Boot applications can select `jfoundry-workflow-jpa-spring-boot-starter` or
`jfoundry-workflow-mybatis-plus-spring-boot-starter`. Quarkus uses `jfoundry-workflow-jpa-quarkus-runtime`
and Helidon MP uses `jfoundry-workflow-jpa-helidon`. Provide a transaction runner for the same resource.
Helidon JPA with JTA is verified on the JVM only. See upstream Helidon issue #8863 for native limitations.

Publish a single `Handlers` bean with stable codes and submit the definition via `engine.submit(definition)`.

```java
var tenant = ContextKey.longKey("tenant");
var handlers = new Handlers();
handlers.register("prepare", execution -> TaskResult.success().output(tenant, 42L));
handlers.register("send", execution -> {
    long id = execution.context().require(tenant);
    return TaskResult.await("service", Long.toString(id), Duration.ofMinutes(5));
});
var definition = new WorkflowDefinition("example", WorkflowDefinition.sequence("root",
        WorkflowDefinition.task("first", "prepare"),
        WorkflowDefinition.task("second", "send")), 1);
```

Use `jfoundry.workflow.worker.enabled=true` to opt into polling. The defaults are capacity 4,
interval `PT1S` and lease `PT1M`. Override `jfoundry.workflow.worker.capacity`,
`jfoundry.workflow.worker.interval`, and `jfoundry.workflow.lease` as needed; configure the
unified framework table prefix via `jfoundry.schema.table-prefix` (default `jfoundry_`).
Spring Boot (`WorkflowProperties`), Quarkus (`QuarkusWorkflowConfig`), and Helidon MP
(`HelidonWorkflowConfig`) validate these keys fail-fast at startup: invalid values (such as
non-positive `lease`, `worker.capacity < 1`, or `worker.interval < 1ms`)
and unknown or flattened keys under `jfoundry.workflow.*` (such as `jfoundry.workflow.worker-enabled`
or the removed `jfoundry.workflow.table-prefix`)
fail startup instead of silently falling back to defaults. Adjust the migration and prefix together. A rolling upgrade must keep handlers and codecs for
in-flight definitions available. A node skips unknown codes. Diagnose them via `unavailableHandlers`.

## Transactions and recovery

Keep business permissions, target selection, operators, remote checks and presentation behind application
ports. The adapter translates each frozen sequence or parallel plan. Explicit codecs and named context keys
avoid reflective type discovery. Save checkpoints through the current task context and call
`requireCurrent()` before irreversible effects. A checkpoint alone does not prove a remote commit.

Use `LOCAL` for short synchronous work sharing the database transaction. The handler, settlement and
before-commit events roll back together. Default `INDEPENDENT` work runs outside the claim transaction.
Confirm unknown outcomes before resuming. Replay requires explicit safety evidence. Outbox is optional
for reliable publication and cannot make arbitrary remote actions atomic.

Withdraw only before first claim. Abandon or resume a failed workflow. An asynchronous wait keeps the
workflow running and frees capacity. The caller polls or receives callbacks and signals the matching
attempt with its observed reference. Retry early signals. Ignore duplicate results. Reject stale results.
A zero wait duration removes the deadline. A recovered remote execution can be observed again with
`STILL_RUNNING`. A verified completion uses `CONFIRMED_COMPLETED` and a verified rollback uses
`CONFIRMED_NOT_EXECUTED`. Successful tasks and historical attempts are preserved.
