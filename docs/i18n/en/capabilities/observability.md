# Observability

Observability is an optional outer adapter. JFoundry application contracts do not create SDKs,
exporters, collectors, samplers, or resource attributes. The host application owns that lifecycle
and selects its telemetry backend.

`jfoundry-observability-otel` provides OpenTelemetry API decorators for framework operations:

- `jfoundry.outbox.persist`
- `jfoundry.outbox.dispatch`
- `jfoundry.inbox.process`
- `jfoundry.lock.acquire`
- `jfoundry.workflow.store.find`, `jfoundry.workflow.store.lock`, `jfoundry.workflow.store.candidates`, `jfoundry.workflow.store.insert`, `jfoundry.workflow.store.update`

The decorator records a span and the `jfoundry.operation.count` counter for each invocation. Its
only attributes are the fixed operation name and a bounded outcome. It never records message IDs,
aggregate IDs, topics, payload keys, consumer names, lock values, or exception text.

```java
OpenTelemetryJFoundryObservability observations =
        new OpenTelemetryJFoundryObservability(openTelemetry);

OutboxRecorder recorder = observations.observe(new OutboxTemplate(store, serializer));
LockExecutor lockExecutor = observations.observe(LockExecutor.create(lockClient));
```

Compose exactly one instrumentation implementation around an operation. In particular, do not
wrap a Spring Micrometer-observed operation with this direct OpenTelemetry decorator, because that
would duplicate spans and metrics.

## Spring Boot

Spring Boot applications can add `jfoundry-observability-spring-boot-starter`. It supplies the
Micrometer Observation API, Spring AOP, and the Actuator runtime, then auto-configures observation
of eligible `OutboxRecorder`, `OutboxDispatcher`, `InboxMessageProcessor`, `LockExecutor`, and
`WorkflowStore` beans, plus a `WorkflowObservation` hook for workflow submission and asynchronous
task execution. When Micrometer Tracing (`Tracer` and `Propagator`) is present, `WorkflowEngine`
captures the W3C `traceparent` on `submit()` and links asynchronous worker task executions back to
the originating trace. The operation names and bounded outcome tags are identical to the direct
OpenTelemetry adapter.

The Spring Boot auto-configuration also wraps `DataSource` beans with `JdbcObservationDataSource`
using standard JDK dynamic proxies (with Spring AOT / Native Image proxy hints registered) to emit
bounded `jfoundry.jdbc.execute` observations (`db.system`, `db.operation`, `db.sql.table`,
`jfoundry.outcome`, and `db.batch.size` for batches) for raw JDBC statements without duplicating an
already-active outer database observation. Set `jfoundry.observability.jdbc.enabled=false` to
disable automatic `DataSource` wrapping.

Micrometer Observation is the only JFoundry instrumentation path for those Spring beans. Configure
metrics registries and an OpenTelemetry tracing bridge through the host application's normal Spring
Boot observability configuration. Do not add `jfoundry-observability-otel` around a Spring bean
already observed by this starter.

The runtime also recognizes an operation already wrapped by `MicrometerJFoundryObservability` and
does not apply its Spring advisor again. Choose either the automatic Spring integration or a manual
Micrometer wrapper as the application composition style.

For cross-service tracing, propagate only the bounded W3C trace context carried by an
`OutboundMessage`; it remains separate from metrics and technical audit data.
