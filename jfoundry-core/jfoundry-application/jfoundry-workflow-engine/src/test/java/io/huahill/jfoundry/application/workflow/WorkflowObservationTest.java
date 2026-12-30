package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.application.transaction.TransactionCallback;
import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.sequence;
import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.task;
import static org.assertj.core.api.Assertions.assertThat;

class WorkflowObservationTest {

    @Test
    void persistsTraceParentOnSubmitAndPassesItToAsyncTaskObservation() {
        var store = new InMemoryStore();
        var handlers = new Handlers();
        handlers.register("step.one", ctx -> TaskResult.success());
        var transactions = new TransactionRunner() {
            @Override
            public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
                return callback.execute();
            }
        };
        var recordedOperations = new ArrayList<String>();
        var recordedTasks = new ArrayList<String>();
        String expectedTraceParent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        var observation = new WorkflowObservation() {
            @Override
            public Optional<String> currentTraceParent() {
                return Optional.of(expectedTraceParent);
            }

            @Override
            public <T> T observeOperation(String operation, String workflowCode, Supplier<T> action) {
                recordedOperations.add(operation + ":" + workflowCode);
                return action.get();
            }

            @Override
            public <T> T observeTask(String workflowCode, String taskKey, String handlerCode,
                                     String parentTraceParent, Supplier<T> action) {
                recordedTasks.add(workflowCode + "|" + taskKey + "|" + handlerCode + "|" + parentTraceParent);
                return action.get();
            }
        };
        var engine = new WorkflowEngine(
                store, transactions, handlers,
                Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), ZoneOffset.UTC),
                Duration.ofSeconds(30),
                new WorkflowEvents(
                        new io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator(List.of()),
                        Runnable::run, () -> {}),
                observation);

        var definition = new WorkflowDefinition("order.fulfill", sequence("root", task("step-1", "step.one")), 1);
        String id = engine.submit(definition);

        assertThat(recordedOperations).containsExactly("jfoundry.workflow.submit:order.fulfill");
        assertThat(store.find(id).orElseThrow().workflow().context().require(WorkflowEngine.TRACEPARENT_KEY))
                .isEqualTo(expectedTraceParent);

        assertThat(engine.dispatch("worker-1")).isTrue();
        assertThat(recordedTasks)
                .containsExactly("order.fulfill|step-1|step.one|" + expectedTraceParent);
    }

    private static final class InMemoryStore implements WorkflowStore {
        private final Map<String, WorkflowSnapshot> rows = new LinkedHashMap<>();

        @Override
        public Optional<WorkflowSnapshot> find(String id) {
            return Optional.ofNullable(rows.get(id));
        }

        @Override
        public Optional<WorkflowSnapshot> lock(String id) {
            return find(id);
        }

        @Override
        public List<String> candidates(Instant now, String after, int limit) {
            return rows.keySet().stream().filter(k -> k.compareTo(after) > 0).limit(limit).toList();
        }

        @Override
        public void insert(WorkflowSnapshot snapshot) {
            rows.put(snapshot.workflow().id(), snapshot);
        }

        @Override
        public void update(WorkflowSnapshot snapshot) {
            rows.put(snapshot.workflow().id(), snapshot);
        }
    }
}
