package io.huahill.jfoundry.infrastructure.workflow.relational;

import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.domain.workflow.*;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static org.junit.jupiter.api.Assertions.*;

class RelationalWorkflowStoreTest {
    @Test
    void roundTripLockRollbackAndOptimisticCheck() throws Exception {
        for (var dialect : List.of("mysql", "postgresql")) {
            try (var connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID()
                    + ";MODE=" + dialect)) {
                install(connection, dialect);
                connection.setAutoCommit(false);
                var store = store(connection);
                var workflow = Workflow.submit("one", new WorkflowDefinition("first",
                        parallel("group", sequence("inner", task("s", "run").when("ok"))), 1));
                var task = Task.create("task", workflow.definition().tasks().getFirst());
                var event = new WorkflowEvent("one", 1, WorkflowEvent.Kind.CREATED, Instant.EPOCH, 1);
                var snapshot = new WorkflowSnapshot(workflow, 0, Map.of("s", task), Map.of(), List.of(event));
                store.insert(snapshot);
                connection.commit();
                assertEquals(List.of("one"), store.candidates(Instant.EPOCH, "", 5));
                assertEquals(snapshot, store.lock("one").orElseThrow());
                var running = task.claim("attempt", "pod", Instant.EPOCH, java.time.Duration.ofSeconds(10));
                var active = workflow.begin().advance(Map.of("s", running.status()),
                        WorkflowContext.empty().with(ContextKey.stringKey("message"), "x\\\"é"));
                var next = new WorkflowSnapshot(active, 1, Map.of("s",running), Map.of("s",true), List.of(event));
                store.update(next);
                assertEquals(next, store.find("one").orElseThrow());
                connection.rollback();
                assertEquals(snapshot, store.find("one").orElseThrow());
                store.update(next);
                connection.commit();
                assertThrows(java.util.ConcurrentModificationException.class, () -> store.update(next));
                connection.rollback();
                assertEquals(next, store(connection).find("one").orElseThrow());
            }
        }
    }

    private static RelationalWorkflowStore store(Connection connection) {
        return new RelationalWorkflowStore("") {
            protected <T> T connected(Function<Connection,T> action) { return action.apply(connection); }
        };
    }

    private static void install(Connection connection, String dialect) throws Exception {
        try (var in = RelationalWorkflowStoreTest.class.getResourceAsStream(
                "/jfoundry/sql/workflow/" + dialect + "/create_workflow.sql");
             var statement = connection.createStatement()) {
            assertNotNull(in);
            var ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("jfoundry_", "");
            for (var sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql);
        }
    }
}
