package io.huahill.jfoundry.infrastructure.observability.spring;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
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
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MicrometerJFoundryObservabilityTest {

    @Test
    void recordsBoundedSignalsWithoutBusinessIdentifiers() throws Exception {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);
        MicrometerJFoundryObservability observations = new MicrometerJFoundryObservability(registry);

        observations.observe((OutboxRecorder) request -> {}).append(OutboxAppendRequest.of(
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
        }).execute(new LockKey("order-confirmation", "lock-secret"), LockOptions.defaults(), () -> null);

        assertThat(completed.contexts).extracting(Observation.Context::getName)
                .containsExactlyInAnyOrder("jfoundry.outbox.persist", "jfoundry.outbox.dispatch",
                        "jfoundry.inbox.process", "jfoundry.lock.acquire");
        String signals = completed.contexts.toString();
        assertThat(signals).contains("jfoundry.operation", "jfoundry.outcome", "success", "processed")
                .doesNotContain("event-secret", "orders.secret", "partition-secret", "message-secret",
                        "consumer-secret", "lock-secret");
    }

    @Test
    void recordsBoundedErrorOutcomeWithoutAttachingTheException() {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);
        MicrometerJFoundryObservability observations = new MicrometerJFoundryObservability(registry);

        OutboxRecorder recorder = request -> {
            throw new IllegalStateException("database password=secret");
        };

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> observations.observe(recorder)
                .append(OutboxAppendRequest.of(
                        "event-secret", "orders.secret", null, "order-confirmed", new Object(), Instant.EPOCH)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("database password=secret");

        assertThat(completed.contexts).singleElement().satisfies(context -> {
            assertThat(context.getLowCardinalityKeyValue("jfoundry.outcome").getValue()).isEqualTo("error");
            assertThat(context.getError()).isNull();
        });
        assertThat(completed.contexts.toString()).doesNotContain("database password=secret", "event-secret", "orders.secret");
    }

    @Test
    void observesWorkflowStoreAndWorkflowTaskWithBoundedTagsOnly() {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);
        MicrometerJFoundryObservability observations = new MicrometerJFoundryObservability(registry);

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
            public List<String> candidates(Instant now, String after, int limit) {
                return List.of();
            }

            @Override
            public void insert(io.huahill.jfoundry.application.workflow.WorkflowSnapshot snapshot) {}

            @Override
            public void update(io.huahill.jfoundry.application.workflow.WorkflowSnapshot snapshot) {}
        });

        store.find("wf-secret-id");
        store.requireCurrent("wf-secret-id", "secret-task-key", "secret-task-id", "att-secret", "worker-secret",
                Instant.EPOCH);
        store.candidates(Instant.EPOCH, "", 10);
        observations.workflowObservation().observeOperation("jfoundry.workflow.submit", "order.fulfill", () -> "wf-secret-id");
        observations.workflowObservation().observeTask("order.fulfill", "secret-task-key", "step.handler", "", () -> "ok");

        assertThat(findCalls.get()).isEqualTo(1);
        assertThat(requireCurrentCalls.get()).isEqualTo(1);
        assertThat(completed.contexts).extracting(Observation.Context::getName)
                .containsExactly("jfoundry.workflow.store.find", "jfoundry.workflow.store.find",
                        "jfoundry.workflow.store.candidates", "jfoundry.workflow.submit",
                        "jfoundry.workflow.task.execute");
        assertThat(completed.contexts.toString())
                .contains("order.fulfill", "step.handler")
                .doesNotContain("wf-secret-id", "secret-task-key", "secret-task-id", "att-secret", "worker-secret");
    }

    private static final class CompletedObservations implements ObservationHandler<Observation.Context> {

        private final List<Observation.Context> contexts = new ArrayList<>();

        @Override
        public void onStop(Observation.Context context) {
            contexts.add(context);
        }

        @Override
        public boolean supportsContext(Observation.Context context) {
            return true;
        }
    }
}
