package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.domain.workflow.*;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static org.junit.jupiter.api.Assertions.*;

class JdbcWorkflowStoreTest {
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

    @Test
    void batchesInsertAndUpdateStatementsAcrossMultiStageWorkflow() throws Exception {
        try (var raw = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=mysql")) {
            install(raw, "mysql");
            raw.setAutoCommit(false);
            var statements = new AtomicInteger();
            var counted = (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[] {Connection.class},
                    (proxy, method, args) -> {
                        if ("prepareStatement".equals(method.getName())) statements.incrementAndGet();
                        return method.invoke(raw, args);
                    });
            var store = store(counted);
            var definition = new WorkflowDefinition("multi",
                    sequence("root",
                            sequence("s1", task("t1", "h1"), task("t2", "h2")),
                            parallel("s2",
                                    sequence("s2a", task("t3", "h3"), task("t4", "h4")),
                                    sequence("s2b", task("t5", "h5"), task("t6", "h6")))),
                    2);
            var workflow = Workflow.submit("wf-batch", definition);
            var tasks = new LinkedHashMap<String, Task>();
            for (var step : definition.tasks()) {
                tasks.put(step.key(), Task.create("id-" + step.key(), step));
            }
            var created = new WorkflowEvent("wf-batch", 1, WorkflowEvent.Kind.CREATED, Instant.EPOCH, 1);
            var snapshot = new WorkflowSnapshot(workflow, 0, tasks, Map.of(), List.of(created));

            statements.set(0);
            store.insert(snapshot);
            raw.commit();
            assertTrue(statements.get() <= 4,
                    "Expected batched insert (<= 4 prepared statements for 5 stages + 6 tasks), got " + statements.get());
            assertEquals(snapshot, store.find("wf-batch").orElseThrow());

            var claimed = tasks.get("t1").claim("att-1", "w1", Instant.EPOCH, java.time.Duration.ofSeconds(10));
            tasks.put("t1", claimed);
            var statuses = new LinkedHashMap<String, TaskStatus>();
            tasks.forEach((k, v) -> statuses.put(k, v.status()));
            var active = workflow.begin().advance(statuses, WorkflowContext.empty());
            var started = new WorkflowEvent("wf-batch", 2, WorkflowEvent.Kind.STARTED, Instant.EPOCH, 1);
            var updated = new WorkflowSnapshot(active, 1, tasks, Map.of(), List.of(created, started));

            statements.set(0);
            store.update(updated);
            raw.commit();
            assertTrue(statements.get() <= 7,
                    "Expected batched update (<= 7 prepared statements for 5 stages + 6 tasks), got " + statements.get());
            assertEquals(updated, store.find("wf-batch").orElseThrow());
        }
    }

    @Test
    void detectsAndTranslatesSqlDeadlockIntoTransientWorkflowStoreException() {
        var mysqlDeadlock = new java.sql.BatchUpdateException(
                "Deadlock found when trying to get lock", "40001", 1213, new int[0],
                new java.sql.SQLException("Deadlock", "40001", 1213));
        assertTrue(JdbcWorkflowStore.isTransientContention(
                new IllegalStateException("JDBC store operation failed", mysqlDeadlock)));
        assertTrue(JdbcWorkflowStore.isTransientContention(
                new java.sql.SQLException("deadlock detected", "40P01", 0)));
        assertFalse(JdbcWorkflowStore.isTransientContention(
                new java.sql.SQLException("syntax error", "42000", 1064)));

        var failingStore = new JdbcWorkflowStore(new JdbcConnectionAccess() {
            @Override
            public <T> T connected(java.util.function.Function<Connection, T> work) {
                throw new IllegalStateException("JDBC store operation failed", mysqlDeadlock);
            }
        }, "");
        assertThrows(TransientWorkflowStoreException.class, () -> failingStore.find("wf-1"));
    }

    private static JdbcWorkflowStore store(Connection connection) {
        return new JdbcWorkflowStore(JdbcConnectionAccess.borrowed(connection), "");
    }

    private static void install(Connection connection, String dialect) throws Exception {
        try (var in = JdbcWorkflowStoreTest.class.getResourceAsStream(
                "/jfoundry/sql/workflow/" + dialect + "/create_workflow.sql");
             var statement = connection.createStatement()) {
            assertNotNull(in);
            var ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("jfoundry_", "");
            for (var sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql);
        }
    }
}
