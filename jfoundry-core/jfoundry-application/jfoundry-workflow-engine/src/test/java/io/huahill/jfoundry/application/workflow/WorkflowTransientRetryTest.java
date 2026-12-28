package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.application.exception.ExternalAccessException;
import io.huahill.jfoundry.application.transaction.TransactionCallback;
import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.sequence;
import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.task;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkflowTransientRetryTest {

    @Test
    void retriesTransientStoreContentionDuringClaimAndSettle() {
        var updateCalls = new AtomicInteger();
        var store = new FlakyStore(updateCalls, 1, 3);
        var handlers = new Handlers();
        handlers.register("step.one", ctx -> TaskResult.success());
        var transactions = new TransactionRunner() {
            @Override
            public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
                return callback.execute();
            }
        };
        var engine = new WorkflowEngine(
                store, transactions, handlers,
                Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), ZoneOffset.UTC),
                Duration.ofSeconds(30));

        String id = engine.submit(new WorkflowDefinition("order.retry", sequence("root", task("step-1", "step.one")), 1));
        assertThat(engine.dispatch("worker-1")).isTrue();
        assertThat(store.find(id).orElseThrow().workflow().status()).isEqualTo(WorkflowStatus.SUCCEEDED);
        // 1st update (claim) fails transiently -> 2nd succeeds; 3rd update (settle) fails transiently -> 4th succeeds.
        assertThat(updateCalls.get()).isEqualTo(4);
    }

    @Test
    void rethrowsAfterExhaustingTransientRetryBudget() {
        var updateCalls = new AtomicInteger();
        var store = new FlakyStore(updateCalls, 1, 2, 3);
        var handlers = new Handlers();
        handlers.register("step.one", ctx -> TaskResult.success());
        var transactions = new TransactionRunner() {
            @Override
            public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
                return callback.execute();
            }
        };
        var engine = new WorkflowEngine(
                store, transactions, handlers,
                Clock.fixed(Instant.parse("2026-12-28T00:00:00Z"), ZoneOffset.UTC),
                Duration.ofSeconds(30));

        engine.submit(new WorkflowDefinition("order.exhaust", sequence("root", task("step-1", "step.one")), 1));
        assertThatThrownBy(() -> engine.dispatch("worker-1"))
                .isInstanceOf(TransientWorkflowStoreException.class)
                .isInstanceOf(ExternalAccessException.class)
                .satisfies(failure -> {
                    var external = (ExternalAccessException) failure;
                    assertThat(external.publicDetail()).isEmpty();
                    assertThat(external.publicDetailCode()).isEmpty();
                });
        assertThat(updateCalls.get()).isEqualTo(3);
    }

    private static final class FlakyStore implements WorkflowStore {
        private final Map<String, WorkflowSnapshot> rows = new LinkedHashMap<>();
        private final AtomicInteger updateCalls;
        private final List<Integer> failOnUpdateCalls;

        private FlakyStore(AtomicInteger updateCalls, Integer... failOnUpdateCalls) {
            this.updateCalls = updateCalls;
            this.failOnUpdateCalls = List.of(failOnUpdateCalls);
        }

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
            int call = updateCalls.incrementAndGet();
            if (failOnUpdateCalls.contains(call)) {
                throw new TransientWorkflowStoreException("Simulated deadlock on update #" + call, null);
            }
            rows.put(snapshot.workflow().id(), snapshot);
        }
    }
}
