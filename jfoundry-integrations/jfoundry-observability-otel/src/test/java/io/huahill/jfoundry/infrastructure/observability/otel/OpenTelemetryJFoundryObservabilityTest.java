package io.huahill.jfoundry.infrastructure.observability.otel;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.huahill.jfoundry.application.inbox.InboxExecutionResult;
import io.huahill.jfoundry.application.inbox.InboxMessageProcessor;
import io.huahill.jfoundry.application.lock.LockExecutor;
import io.huahill.jfoundry.application.lock.LockKey;
import io.huahill.jfoundry.application.lock.LockOptions;
import io.huahill.jfoundry.application.outbox.OutboxAppendRequest;
import io.huahill.jfoundry.application.outbox.OutboxDispatcher;
import io.huahill.jfoundry.application.outbox.OutboxRecorder;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class OpenTelemetryJFoundryObservabilityTest {

    @Test
    void recordsBoundedSignalsWithoutBusinessIdentifiers() throws Exception {
        InMemorySpanExporter spanExporter = InMemorySpanExporter.create();
        InMemoryMetricReader metricReader = InMemoryMetricReader.create();
        OpenTelemetry telemetry = telemetry(spanExporter, metricReader);
        OpenTelemetryJFoundryObservability observations = new OpenTelemetryJFoundryObservability(telemetry);

        OutboxRecorder recorder = request -> {};
        observations.observe(recorder).append(OutboxAppendRequest.of(
                "event-secret", "orders.secret", "partition-secret", "order-confirmed", new Object(), Instant.EPOCH));
        observations.observe((OutboxDispatcher) batchSize -> {}).dispatch(10);
        observations.observe((InboxMessageProcessor) (messageId, consumer, handler) -> {
            handler.handle();
            return InboxExecutionResult.PROCESSED;
        }).executeOnce("message-secret", "consumer-secret", () -> {});
        observations.observe(new LockExecutor() {
            @Override
            public <T> T execute(LockKey key, LockOptions options,
                                 io.huahill.jfoundry.application.lock.LockCallback<T> callback) throws Exception {
                return callback.execute();
            }
        })
                .execute(new LockKey("order-confirmation", "lock-secret"), LockOptions.defaults(), () -> null);

        assertThat(spanExporter.getFinishedSpanItems())
                .extracting(span -> span.getName())
                .containsExactlyInAnyOrder("jfoundry.outbox.persist", "jfoundry.outbox.dispatch",
                        "jfoundry.inbox.process", "jfoundry.lock.acquire");
        assertThat(metricReader.collectAllMetrics())
                .allSatisfy(metric -> assertThat(metric.getName()).isEqualTo("jfoundry.operation.count"));

        String serializedSignals = spanExporter.getFinishedSpanItems().toString()
                + metricReader.collectAllMetrics();
        assertThat(serializedSignals)
                .doesNotContain("event-secret", "orders.secret", "partition-secret", "message-secret",
                        "consumer-secret", "lock-secret");
    }

    @Test
    void recordsOnlyBoundedErrorOutcomeWhenDelegateFails() {
        InMemorySpanExporter spanExporter = InMemorySpanExporter.create();
        InMemoryMetricReader metricReader = InMemoryMetricReader.create();
        OpenTelemetryJFoundryObservability observations = new OpenTelemetryJFoundryObservability(
                telemetry(spanExporter, metricReader));

        OutboxRecorder recorder = request -> {
            throw new IllegalStateException("database password=secret");
        };

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> observations.observe(recorder)
                .append(OutboxAppendRequest.of(
                        "event-secret", "orders.secret", null, "order-confirmed", new Object(), Instant.EPOCH)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("database password=secret");

        String serializedSignals = spanExporter.getFinishedSpanItems().toString()
                + metricReader.collectAllMetrics();
        assertThat(serializedSignals)
                .contains("jfoundry.outbox.persist", "error")
                .doesNotContain("database password=secret", "event-secret", "orders.secret");
    }

    @Test
    void propagatesW3cTraceParentAcrossAsyncWorkflowTaskBoundary() {
        InMemorySpanExporter spanExporter = InMemorySpanExporter.create();
        InMemoryMetricReader metricReader = InMemoryMetricReader.create();
        OpenTelemetry telemetry = telemetry(spanExporter, metricReader);
        OpenTelemetryJFoundryObservability observations = new OpenTelemetryJFoundryObservability(telemetry);
        var workflowObservation = observations.workflowObservation();

        String capturedTraceParent = workflowObservation.observeOperation(
                "jfoundry.workflow.submit", "ci.env.create",
                () -> workflowObservation.currentTraceParent().orElseThrow());

        // Simulate background worker thread with empty current context
        workflowObservation.observeTask("ci.env.create", "secret-task-id", "CI_ENV_MKS_INSTALL",
                capturedTraceParent, () -> "ok");

        var spans = spanExporter.getFinishedSpanItems();
        assertThat(spans).hasSize(2);
        assertThat(spans.get(0).getName()).isEqualTo("jfoundry.workflow.submit");
        assertThat(spans.get(1).getName()).isEqualTo("jfoundry.workflow.task.execute");
        assertThat(spans.get(1).getTraceId()).isEqualTo(spans.get(0).getTraceId());
        assertThat(spans.get(1).getParentSpanId()).isEqualTo(spans.get(0).getSpanId());
        assertThat(spans.toString()).doesNotContain("secret-task-id");
    }

    @Test
    void forwardsWorkflowStoreRequireCurrentAndReadQueriesWithBoundedTags() {
        InMemorySpanExporter spanExporter = InMemorySpanExporter.create();
        InMemoryMetricReader metricReader = InMemoryMetricReader.create();
        OpenTelemetry telemetry = telemetry(spanExporter, metricReader);
        OpenTelemetryJFoundryObservability observations = new OpenTelemetryJFoundryObservability(telemetry);
        var requireCurrentCalls = new java.util.concurrent.atomic.AtomicInteger();
        var findCalls = new java.util.concurrent.atomic.AtomicInteger();

        var store = observations.observe(new io.huahill.jfoundry.application.workflow.WorkflowStore() {
            @Override
            public java.util.Optional<io.huahill.jfoundry.application.workflow.WorkflowSnapshot> find(String id) {
                findCalls.incrementAndGet();
                return java.util.Optional.empty();
            }

            @Override
            public java.util.Optional<io.huahill.jfoundry.application.workflow.WorkflowSnapshot> lock(String id) {
                return java.util.Optional.empty();
            }

            @Override
            public void requireCurrent(String workflowId, String taskKey, String taskId,
                                       String attemptId, String worker, Instant now) {
                requireCurrentCalls.incrementAndGet();
            }

            @Override
            public java.util.List<String> candidates(Instant now, String after, int limit) {
                return java.util.List.of();
            }

            @Override
            public void insert(io.huahill.jfoundry.application.workflow.WorkflowSnapshot snapshot) {}

            @Override
            public void update(io.huahill.jfoundry.application.workflow.WorkflowSnapshot snapshot) {}

            @Override
            public java.util.Optional<String> findTaskCheckpoint(String taskId) {
                return java.util.Optional.of("cp");
            }
        });

        store.requireCurrent("wf-secret", "task-key-secret", "task-id-secret", "att-secret", "worker-secret",
                Instant.EPOCH);
        assertThat(store.findTaskCheckpoint("task-id-secret")).contains("cp");
        assertThat(findCalls.get()).isZero();
        assertThat(requireCurrentCalls.get()).isEqualTo(1);
        assertThat(spanExporter.getFinishedSpanItems())
                .extracting(span -> span.getName())
                .containsExactly("jfoundry.workflow.store.find", "jfoundry.workflow.store.find");
        assertThat(spanExporter.getFinishedSpanItems().toString())
                .doesNotContain("wf-secret", "task-key-secret", "task-id-secret", "att-secret", "worker-secret");
    }

    private static OpenTelemetry telemetry(InMemorySpanExporter spanExporter, InMemoryMetricReader metricReader) {
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
                .build();
        SdkMeterProvider meterProvider = SdkMeterProvider.builder()
                .registerMetricReader(metricReader)
                .build();
        return OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .setMeterProvider(meterProvider)
                .build();
    }
}
