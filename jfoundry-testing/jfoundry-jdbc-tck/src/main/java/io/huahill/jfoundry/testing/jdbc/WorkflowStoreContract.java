package io.huahill.jfoundry.testing.jdbc;

import io.huahill.jfoundry.application.workflow.WorkflowEvent;
import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.domain.workflow.Task;
import io.huahill.jfoundry.domain.workflow.Workflow;
import io.huahill.jfoundry.domain.workflow.WorkflowContext;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static org.junit.jupiter.api.Assertions.*;

public final class WorkflowStoreContract {
    private WorkflowStoreContract() {}

    public static void verify(JdbcFixture db) throws SQLException {
        try (var c = db.open()) {
            c.setAutoCommit(false);
            var store = new JdbcWorkflowStore(db.access(c), "jfoundry_");
            var now = Instant.parse("2025-02-03T04:05:06Z");
            var flow = Workflow.submit("flow", new WorkflowDefinition("plan", sequence("root", task("s", "run")), 1));
            var task = Task.create("task", flow.definition().tasks().getFirst());
            var events = List.of(new WorkflowEvent("flow", 1, WorkflowEvent.Kind.CREATED, now, 1));
            var snapshot = new WorkflowSnapshot(flow, 0, Map.of("s", task), Map.of(), events);
            store.insert(snapshot);
            c.commit();
            assertEquals(List.of("flow"), store.candidates(now, "", 1));
            assertTrue(store.candidates(now, "flow", 1).isEmpty());
            assertEquals(snapshot, store.lock("flow").orElseThrow());
            var running = task.claim("attempt", "host", now, Duration.ofSeconds(60));
            var active = flow.begin().advance(Map.of("s", running.status()), WorkflowContext.empty());
            var next = new WorkflowSnapshot(active, 1, Map.of("s", running), Map.of(), events);
            store.update(next);
            c.commit();
            assertThrows(ConcurrentModificationException.class, () -> store.update(next));
            c.rollback();
            assertEquals(next, store.find("flow").orElseThrow());
            c.rollback();
        }
    }
}
