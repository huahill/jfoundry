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
import java.util.Optional;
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
            store.update(snapshot, updated);
            raw.commit();
            assertTrue(statements.get() <= 5,
                    "Expected diff-based batched update (<= 5 prepared statements), got " + statements.get());
            assertEquals(updated, store.find("wf-batch").orElseThrow());
        }
    }

    @Test
    void separatesDispatchableCandidatesFromExpiredActiveWorkflows() throws Exception {
        for (var dialect : List.of("mysql", "postgresql")) {
            try (var connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID()
                    + ";MODE=" + dialect)) {
                install(connection, dialect);
                connection.setAutoCommit(false);
                var store = store(connection);
                var now = Instant.parse("2026-01-01T00:00:00Z");

                // 1. Sequential workflow with 2 steps: while step 1 is RUNNING or WAITING_ASYNC,
                // step 2 is WAITING but not claimable, so candidates() must exclude it.
                var seqDef = new WorkflowDefinition("seq",
                        sequence("root", task("t1", "h1"), task("t2", "h2")), 1);
                var seqFlow = Workflow.submit("wf-seq", seqDef);
                var seqTasks = new LinkedHashMap<String, Task>();
                for (var step : seqDef.tasks()) seqTasks.put(step.key(), Task.create("seq-" + step.key(), step));
                var seqCreated = new WorkflowEvent("wf-seq", 1, WorkflowEvent.Kind.CREATED, now, 1);
                var seqSnap = new WorkflowSnapshot(seqFlow, 0, seqTasks, Map.of(), List.of(seqCreated));
                store.insert(seqSnap);
                connection.commit();

                assertEquals(List.of("wf-seq"), store.candidates(now, "", 10));
                assertTrue(store.expiredCandidates(now, "", 10).isEmpty());

                // Claim step 1 with 10s lease -> running, not expired yet
                var runningT1 = seqTasks.get("t1").claim("a1", "w1", now, java.time.Duration.ofSeconds(10));
                var seqTasksRun = new LinkedHashMap<>(seqTasks);
                seqTasksRun.put("t1", runningT1);
                var seqStatusesRun = Map.of("t1", runningT1.status(), "t2", TaskStatus.WAITING);
                var seqRunSnap = new WorkflowSnapshot(seqFlow.begin().advance(seqStatusesRun, WorkflowContext.empty()),
                        1, seqTasksRun, Map.of(), List.of(seqCreated));
                store.update(seqSnap, seqRunSnap);
                connection.commit();

                assertTrue(store.candidates(now.plusSeconds(5), "", 10).isEmpty(),
                        "Busy sequential workflow must not be returned by candidates()");
                assertTrue(store.expiredCandidates(now.plusSeconds(5), "", 10).isEmpty());
                assertEquals(List.of("wf-seq"), store.expiredCandidates(now.plusSeconds(11), "", 10),
                        "Expired lease must be returned by expiredCandidates()");

                // Move step 1 to WAITING_ASYNC with 30s timeout -> still not claimable until signaled
                var waitingT1 = runningT1.await("a1", "w1", now.plusSeconds(1), "mks", "job-1",
                        java.time.Duration.ofSeconds(30));
                var seqTasksWait = new LinkedHashMap<>(seqTasksRun);
                seqTasksWait.put("t1", waitingT1);
                var seqStatusesWait = Map.of("t1", waitingT1.status(), "t2", TaskStatus.WAITING);
                var seqWaitSnap = new WorkflowSnapshot(seqRunSnap.workflow().advance(seqStatusesWait, WorkflowContext.empty()),
                        2, seqTasksWait, Map.of(), List.of(seqCreated));
                store.update(seqRunSnap, seqWaitSnap);
                connection.commit();

                assertTrue(store.candidates(now.plusSeconds(10), "", 10).isEmpty(),
                        "Sequential workflow waiting on async callback must not be returned by candidates()");
                assertTrue(store.expiredCandidates(now.plusSeconds(10), "", 10).isEmpty());
                assertEquals(List.of("wf-seq"), store.expiredCandidates(now.plusSeconds(35), "", 10));

                // 2. Parallel workflow with max_parallelism=2 and 1 RUNNING + 1 WAITING must still be claimable
                var parDef = new WorkflowDefinition("par",
                        parallel("root", task("p1", "h1"), task("p2", "h2")), 2);
                var parFlow = Workflow.submit("wf-par", parDef);
                var parTasks = new LinkedHashMap<String, Task>();
                for (var step : parDef.tasks()) parTasks.put(step.key(), Task.create("par-" + step.key(), step));
                var parCreated = new WorkflowEvent("wf-par", 1, WorkflowEvent.Kind.CREATED, now, 1);
                var parSnap = new WorkflowSnapshot(parFlow, 0, parTasks, Map.of(), List.of(parCreated));
                store.insert(parSnap);
                var parP1Run = parTasks.get("p1").claim("pa1", "w1", now, java.time.Duration.ofSeconds(10));
                var parTasksRun = new LinkedHashMap<>(parTasks);
                parTasksRun.put("p1", parP1Run);
                var parRunSnap = new WorkflowSnapshot(
                        parFlow.begin().advance(Map.of("p1", parP1Run.status(), "p2", TaskStatus.WAITING), WorkflowContext.empty()),
                        1, parTasksRun, Map.of(), List.of(parCreated));
                store.update(parSnap, parRunSnap);
                connection.commit();

                assertEquals(List.of("wf-par"), store.candidates(now.plusSeconds(1), "", 10),
                        "Parallel workflow below max_parallelism must remain claimable");

                // 3. Nested parallel parent group (no direct tasks on parallel group) with child sequence stages
                var nestedDef = new WorkflowDefinition("nested-par",
                        parallel("par-root",
                                sequence("branch-a", task("na", "h1")),
                                sequence("branch-b", task("nb", "h2"))), 2);
                var nestedFlow = Workflow.submit("wf-nested-par", nestedDef);
                var nestedTasks = new LinkedHashMap<String, Task>();
                for (var step : nestedDef.tasks()) nestedTasks.put(step.key(), Task.create("np-" + step.key(), step));
                var nestedCreated = new WorkflowEvent("wf-nested-par", 1, WorkflowEvent.Kind.CREATED, now, 1);
                var nestedSnap = new WorkflowSnapshot(nestedFlow, 0, nestedTasks, Map.of(), List.of(nestedCreated));
                store.insert(nestedSnap);
                var naRun = nestedTasks.get("na").claim("npa1", "w1", now, java.time.Duration.ofSeconds(10));
                var nestedTasksRun = new LinkedHashMap<>(nestedTasks);
                nestedTasksRun.put("na", naRun);
                var nestedRunSnap = new WorkflowSnapshot(
                        nestedFlow.begin().advance(Map.of("na", naRun.status(), "nb", TaskStatus.WAITING), WorkflowContext.empty()),
                        1, nestedTasksRun, Map.of(), List.of(nestedCreated));
                store.update(nestedSnap, nestedRunSnap);
                connection.commit();

                assertTrue(store.candidates(now.plusSeconds(1), "", 10).contains("wf-nested-par"),
                        "Nested parallel workflow with child sequence stages must remain claimable");
            }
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

    @Test
    void queriesWaitingExternalTasksCheckpointsAndOpenWorkCounts() throws Exception {
        for (var dialect : List.of("mysql", "postgresql")) {
            try (var connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID()
                    + ";MODE=" + dialect)) {
                install(connection, dialect);
                connection.setAutoCommit(false);
                var store = store(connection);
                var now = Instant.parse("2026-01-01T00:00:00Z");

                var def = new WorkflowDefinition("ext",
                        sequence("root", task("t1", "h1"), task("t2", "h2")), 1);
                var flow = Workflow.submit("wf-ext", def);
                var tasks = new LinkedHashMap<String, Task>();
                for (var step : def.tasks()) tasks.put(step.key(), Task.create("task-" + step.key(), step));
                var created = new WorkflowEvent("wf-ext", 1, WorkflowEvent.Kind.CREATED, now, 1);
                var snap = new WorkflowSnapshot(flow, 0, tasks, Map.of(), List.of(created));
                store.insert(snap);
                connection.commit();

                assertEquals(new WorkflowOpenWork(1, 2), store.openWork());
                assertTrue(store.waitingExternalTasks("MKS", "", 10).isEmpty());
                assertTrue(store.findTaskCheckpoint("task-t1").isEmpty());

                var claimed = tasks.get("t1").claim("att-1", "w1", now, java.time.Duration.ofSeconds(30))
                        .checkpoint("att-1", "w1", now, "cp-1")
                        .await("att-1", "w1", now.plusSeconds(1), "MKS", "ext-1", java.time.Duration.ofSeconds(60));
                var nextTasks = new LinkedHashMap<>(tasks);
                nextTasks.put("t1", claimed);
                var nextSnap = new WorkflowSnapshot(
                        flow.begin().advance(Map.of("t1", claimed.status(), "t2", TaskStatus.WAITING),
                                WorkflowContext.empty()),
                        1, nextTasks, Map.of(), List.of(created));
                store.update(snap, nextSnap);
                connection.commit();

                assertEquals(Optional.of("cp-1"), store.findTaskCheckpoint("task-t1"));
                assertTrue(store.findTaskCheckpoint("missing-task").isEmpty());

                var waiting = store.waitingExternalTasks("MKS", "", 10);
                assertEquals(1, waiting.size());
                var expected = new WaitingExternalTask("task-t1", "wf-ext", "t1", "MKS", "ext-1",
                        "att-1", now.plusSeconds(61));
                assertEquals(expected, waiting.getFirst());
                assertEquals(Optional.of(expected), store.findExternalTask("task-t1"));
                assertTrue(store.waitingExternalTasks("MKS", "task-t1", 10).isEmpty());
                assertTrue(store.waitingExternalTasks("OTHER", "", 10).isEmpty());
                assertTrue(store.findExternalTask("missing-task").isEmpty());
                assertEquals(new WorkflowOpenWork(1, 2), store.openWork());

                var done1 = claimed.signal("att-1", TaskStatus.SUCCEEDED, now.plusSeconds(2), "");
                var done2 = tasks.get("t2").claim("att-2", "w1", now.plusSeconds(3), java.time.Duration.ofSeconds(30))
                        .succeed("att-2", "w1", now.plusSeconds(4));
                var finishedTasks = new LinkedHashMap<String, Task>();
                finishedTasks.put("t1", done1);
                finishedTasks.put("t2", done2);
                var finishedSnap = new WorkflowSnapshot(
                        nextSnap.workflow().advance(Map.of("t1", done1.status(), "t2", done2.status()),
                                WorkflowContext.empty()),
                        2, finishedTasks, Map.of(), List.of(created));
                store.update(nextSnap, finishedSnap);
                connection.commit();

                assertEquals(new WorkflowOpenWork(0, 0), store.openWork());
                assertTrue(store.waitingExternalTasks("MKS", "", 10).isEmpty());
            }
        }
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
