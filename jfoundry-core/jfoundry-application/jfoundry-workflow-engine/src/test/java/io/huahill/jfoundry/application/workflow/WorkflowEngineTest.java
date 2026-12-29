package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.application.transaction.TransactionCallback;
import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.domain.workflow.*;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static io.huahill.jfoundry.domain.workflow.WorkflowStatus.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkflowEngineTest {
    private final Memory store = new Memory();
    private final Handlers handlers = new Handlers();
    private final Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    private final WorkflowEngine engine = new WorkflowEngine(store, store, handlers, clock, Duration.ofMinutes(1));

    @Test
    void conditionalDecisionsAndCompletedTasksSurviveManualResume() {
        var checks = new AtomicInteger();
        var calls = new AtomicInteger();
        var tenant = ContextKey.longKey("tenant");
        handlers.condition("needed", c -> checks.incrementAndGet() == 1);
        handlers.register("first", c -> TaskResult.success().output(tenant, 77L));
        handlers.register("later", c -> {
            assertEquals(77L, c.context().require(tenant));
            return calls.incrementAndGet() == 1 ? TaskResult.failure("REJECTED") : TaskResult.success();
        });
        var id = engine.submit(new WorkflowDefinition("flow", sequence("root",
                task("one","first"), task("two","later").when("needed")), 1));
        assertTrue(engine.dispatch("pod"));
        assertTrue(engine.dispatch("pod"));
        assertEquals(FAILED, store.read(id).workflow().status());
        engine.resume(id, Map.of());
        assertTrue(engine.dispatch("pod"));
        assertEquals(SUCCEEDED, store.read(id).workflow().status());
        assertEquals(1, checks.get());
        assertEquals(1, store.read(id).tasks().get("one").attempts().size());
        assertEquals(2, store.read(id).tasks().get("two").attempts().size());
        assertFalse(engine.dispatch("pod"));
    }

    @Test
    void externalSignalsAreFencedByTheWaitIdentity() {
        handlers.register("install", c -> TaskResult.await("remote", "42", Duration.ZERO));
        var id = engine.submit(new WorkflowDefinition("job", sequence("root", task("a","install")), 1));
        assertEquals(SignalResult.NOT_READY, engine.signal(id,"a","t", TaskStatus.SUCCEEDED, "ok"));
        engine.dispatch("pod");
        var token = store.read(id).tasks().get("a").latest().id();
        assertEquals(SignalResult.STALE, engine.signal(id,"a","old", TaskStatus.SUCCEEDED, "ok"));
        assertEquals(SignalResult.ACCEPTED, engine.signal(id,"a",token, TaskStatus.SUCCEEDED, "ok"));
        assertEquals(SignalResult.ALREADY_APPLIED, engine.signal(id,"a",token, TaskStatus.SUCCEEDED, "ok"));
        assertEquals(SignalResult.STALE, engine.signal(id,"a",token, TaskStatus.FAILED, "no"));
        assertEquals(SignalResult.NOT_FOUND, engine.signal("absent","a",token, TaskStatus.FAILED, "no"));
    }

    @Test
    void localFailureRollsBackAndIndependentExecutionIsOutsideTheClaimTransaction() {
        var rolledBack = new AtomicBoolean();
        store.rollback = () -> rolledBack.set(true);
        handlers.register("local", c -> {
            assertTrue(store.active());
            return TaskResult.failure("REJECTED");
        });
        var local = new TaskPolicy(TaskTransactionMode.LOCAL, ReplayPolicy.FORBID_REPLAY,
                1, Duration.ZERO, false, Duration.ZERO);
        var id = engine.submit(new WorkflowDefinition("job", sequence("root",
                task("a","local").withPolicy(local)), 1));
        engine.dispatch("pod");
        assertTrue(rolledBack.get());
        assertEquals(FAILED, store.read(id).workflow().status());
        handlers.register("external", c -> {
            assertFalse(store.active());
            c.saveCheckpoint("durable");
            throw new IllegalStateException("lost reply");
        });
        var uncertain = engine.submit(new WorkflowDefinition("next", sequence("root", task("a","external")), 1));
        engine.dispatch("pod");
        var task = store.read(uncertain).tasks().get("a");
        assertEquals("durable", task.checkpoint());
        assertEquals(OutcomeCertainty.UNKNOWN, task.latest().certainty());
        assertThrows(IllegalStateException.class, () -> engine.resume(uncertain, Map.of()));
        engine.resume(uncertain, Map.of("a", Recovery.CONFIRMED_COMPLETED));
        assertEquals(SUCCEEDED, store.read(uncertain).workflow().status());
    }

    @Test
    void conditionFalseAndConditionErrorAreDifferent() {
        handlers.register("sql", c -> fail("must not execute"));
        var attempts = new AtomicInteger();
        handlers.condition("optional", context -> {
            if (attempts.getAndIncrement() == 0) throw new IllegalStateException();
            return false;
        });
        var id = engine.submit(new WorkflowDefinition("job", sequence("root", task("app","sql").when("optional")), 1));
        engine.dispatch("pod");
        assertEquals(FAILED, store.read(id).workflow().status());
        engine.resume(id, Map.of());
        engine.dispatch("pod");
        assertEquals(TaskStatus.SKIPPED, store.read(id).tasks().get("app").status());
        assertEquals(SUCCEEDED, store.read(id).workflow().status());
    }

    @Test
    void rolledBackLocalExceptionBecomesConfirmedFailure() {
        handlers.register("local", c -> { throw new IllegalArgumentException("validation"); });
        var local = new TaskPolicy(TaskTransactionMode.LOCAL, ReplayPolicy.FORBID_REPLAY,
                1, Duration.ZERO, false, Duration.ZERO);
        var id = engine.submit(new WorkflowDefinition("job",
                sequence("root", task("a","local").withPolicy(local)), 1));
        engine.dispatch("pod");
        assertEquals(FAILED, store.read(id).workflow().status());
        assertEquals(OutcomeCertainty.CONFIRMED, store.read(id).tasks().get("a").latest().certainty());
    }

    @Test
    void unrecognizedHandlersAreDiagnosableAndNotClaimed() {
        handlers.register("new", c -> TaskResult.success());
        var id = engine.submit(new WorkflowDefinition("job", sequence("root", task("a","new")), 1));
        var oldPod = new WorkflowEngine(store, store, new Handlers(), clock, Duration.ofSeconds(10));
        assertFalse(oldPod.dispatch("old"));
        assertEquals(List.of("new"), oldPod.unavailableHandlers(id));
        assertEquals(WAITING, store.read(id).workflow().status());
        assertThrows(IllegalArgumentException.class, () -> handlers.register("new", c -> TaskResult.success()));
    }

    @Test
    void rejectingExecutorCannotStrandAClaimOrConsumeCapacity() {
        handlers.register("work", c -> TaskResult.success());
        var id = engine.submit(new WorkflowDefinition("job", sequence("root", task("a","work")), 1));
        try (var runtime = new WorkflowRuntime(engine, "pod", 1, runnable -> {
            throw new java.util.concurrent.RejectedExecutionException();
        }, error -> {})) {
            assertFalse(runtime.dispatch());
            assertEquals(1, runtime.availableCapacity());
            assertEquals(WAITING, store.read(id).workflow().status());
        }
    }

    @Test
    void cancellingAnExternalWaitStopsTheSequence() {
        handlers.register("wait", c -> TaskResult.await("mks", "draft", Duration.ZERO));
        var id = engine.submit(new WorkflowDefinition("job",
                sequence("root", task("a","wait"), task("b","wait")), 1));
        engine.dispatch("pod");
        var token = store.read(id).tasks().get("a").latest().id();
        assertThrows(RuntimeException.class, () -> engine.withdraw(id));
        assertEquals(SignalResult.ACCEPTED, engine.signal(id,"a",token, TaskStatus.CANCELLED, "deleted"));
        assertEquals(CANCELLED, store.read(id).workflow().status());
        assertTrue(store.read(id).tasks().get("b").attempts().isEmpty());
    }

    @Test
    void vetoDuringLocalSettlementRollsBackBeforeRecordingFailure() {
        var rollback = new AtomicBoolean();
        store.rollback = () -> rollback.set(true);
        var coordinator = new io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator(List.of()) {
            @Override
            public void dispatchBeforeCommit(List<? extends org.jmolecules.event.types.DomainEvent> batch) {
                for (var event : batch) {
                    if (event instanceof WorkflowEvent fact && fact.kind() == WorkflowEvent.Kind.SUCCEEDED) {
                        throw new IllegalStateException("veto");
                    }
                }
            }
        };
        handlers.register("save", c -> TaskResult.success());
        var tested = new WorkflowEngine(store, store, handlers, clock, Duration.ofMinutes(1),
                new WorkflowEvents(coordinator, callback -> {}, () -> {}));
        var local = new TaskPolicy(TaskTransactionMode.LOCAL, ReplayPolicy.FORBID_REPLAY,
                1, Duration.ZERO, false, Duration.ZERO);
        var id = tested.submit(new WorkflowDefinition("job", sequence("root",
                task("a", "save").withPolicy(local)), 1));
        tested.dispatch("pod");
        assertTrue(rollback.get());
        assertEquals(FAILED, store.read(id).workflow().status());
        assertTrue(store.read(id).events().stream().noneMatch(event -> event.kind() == WorkflowEvent.Kind.SUCCEEDED));
    }

    @Test
    void waitRevisionRejectsStaleTargetsAndPreservesTheAttempt() {
        var account = ContextKey.longKey("account");
        handlers.register("observe", c -> {
            assertEquals(1, c.round());
            assertEquals(42L, c.context().require(account));
            return TaskResult.await("remote", "draft", Duration.ZERO);
        });
        var id = engine.submit(new WorkflowDefinition("watch", sequence("root", task("one", "observe")), 1),
                WorkflowContext.empty().with(account, 42L));
        engine.dispatch("node");
        var token = store.read(id).tasks().get("one").latest().id();
        var until = clock.instant().plusSeconds(60);
        assertEquals(SignalResult.ACCEPTED, engine.reviseWait(id, "one", token, "draft", "job", until));
        assertEquals(SignalResult.STALE, engine.reviseWait(id, "one", token, "draft", "other", until));
        assertEquals(SignalResult.STALE, engine.signal(id, "one", token, "draft", TaskStatus.SUCCEEDED, "done"));
        assertEquals(until, store.read(id).tasks().get("one").deadline());
        assertEquals(SignalResult.ACCEPTED, engine.signal(id, "one", token, "job", TaskStatus.SUCCEEDED, "done"));
        assertEquals(SUCCEEDED, store.read(id).workflow().status());
    }

    @Test
    void expiredRemoteWaitCanBeReattachedWithoutReplayingTheCommand() {
        var calls = new AtomicInteger();
        handlers.register("remote", c -> {
            calls.incrementAndGet();
            return TaskResult.await("service", "job", Duration.ofSeconds(1));
        });
        var id = engine.submit(new WorkflowDefinition("job", sequence("root", task("a", "remote")), 1));
        engine.dispatch("old");
        var previous = store.read(id).tasks().get("a").latest().id();
        var later = new WorkflowEngine(store, store, handlers, Clock.offset(clock, Duration.ofSeconds(2)),
                Duration.ofMinutes(1));
        assertTrue(later.recoverExpired());
        assertThrows(IllegalStateException.class, () -> later.resume(id, Map.of()));
        later.resume(id, Map.of("a", Recovery.STILL_RUNNING));
        assertFalse(later.dispatch("new"));
        var next = store.read(id).tasks().get("a").latest().id();
        assertNotEquals(previous, next);
        assertEquals(SignalResult.STALE, later.signal(id, "a", previous, TaskStatus.SUCCEEDED, "ok"));
        assertEquals(SignalResult.ACCEPTED, later.signal(id, "a", next, TaskStatus.SUCCEEDED, "ok"));
        assertEquals(1, calls.get());
        assertEquals(2, store.read(id).tasks().get("a").attempts().size());
    }

    @Test
    void publishesIntermediateProgressWithoutRecordingHeartbeatsInHistory() {
        var progress = new AtomicInteger();
        io.huahill.jfoundry.application.event.BeforeCommitDomainEventDispatcher listener =
                events -> events.stream().filter(WorkflowProgress.class::isInstance).forEach(event -> progress.incrementAndGet());
        var coordinator = new io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator(List.of(listener));
        var tested = new WorkflowEngine(store, store, handlers, clock, Duration.ofSeconds(5),
                new WorkflowEvents(coordinator, callback -> {}, () -> {}));
        handlers.register("pause", c -> {
            c.saveCheckpoint("one");
            return TaskResult.await("remote", "job", Duration.ZERO);
        });
        var id = tested.submit(new WorkflowDefinition("job", sequence("root", task("a", "pause")), 1));
        tested.dispatch("worker");
        assertEquals(1, progress.get());
        assertEquals(2, store.read(id).events().size());
    }

    @Test
    void withdrawalRecordsTheRequestAndTerminalFactInOneRevision() {
        handlers.register("save", ignored -> TaskResult.success());
        var id = engine.submit(new WorkflowDefinition("job", sequence("root", task("a", "save")), 1));
        engine.withdraw(id);
        var snapshot = store.read(id);
        assertEquals(1, snapshot.version());
        assertEquals(List.of("CREATED", "CANCEL_REQUESTED", "CANCELLED"),
                snapshot.events().stream().map(event -> event.kind().name()).toList());
        assertEquals(CANCELLED, snapshot.workflow().status());
        assertFalse(engine.dispatch("worker"));
    }

    @Test
    void runtimeTickAssignsDistinctCandidatesWithoutRedundantLocks() throws Exception {
        var started = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var done = new java.util.concurrent.CountDownLatch(1);
        handlers.register("slow", ignored -> {
            started.countDown();
            try {
                assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            done.countDown();
            return TaskResult.success();
        });
        var id = engine.submit(new WorkflowDefinition("job", sequence("root", task("a", "slow")), 1));
        store.expiredOnly = true;
        store.locks.set(0);
        try (var runtime = new WorkflowRuntime(engine, "pod", 8, error -> fail(error))) {
            runtime.start(Duration.ofSeconds(10));
            assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
            // With 8 slots and 1 ready workflow, only 1 lock call should happen for claiming.
            assertEquals(1, store.locks.get());
            release.countDown();
            assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(SUCCEEDED, store.read(id).workflow().status());
    }

    @Test
    void recoverExpiredUsesExpiredCandidatesInsteadOfDispatchCandidates() {
        handlers.register("wait", ignored -> TaskResult.await("remote", "ref-1", Duration.ofSeconds(30)));
        var id = engine.submit(new WorkflowDefinition("job",
                sequence("root", task("a", "wait"), task("b", "wait")), 1));
        assertTrue(engine.dispatch("pod"));
        store.locks.set(0);
        store.expiredOnly = true;
        assertFalse(engine.recoverExpired());
        assertEquals(0, store.locks.get(), "Non-expired active workflow must not be locked during recovery");
    }

    @Test
    void submitGeneratesMonotonicUuidV7Identifiers() {
        var fixedInstant = Instant.parse("2026-06-01T12:00:00Z");
        var timedEngine = new WorkflowEngine(store, store, handlers,
                Clock.fixed(fixedInstant, ZoneOffset.UTC), Duration.ofMinutes(1));
        handlers.register("step", ignored -> TaskResult.success());
        var definition = new WorkflowDefinition("ordered", sequence("root", task("a", "step")), 1);
        String previous = "";
        for (int i = 0; i < 20; i++) {
            String id = timedEngine.submit(definition);
            var parsed = java.util.UUID.fromString(id);
            assertEquals(7, parsed.version());
            assertEquals(2, parsed.variant());
            assertEquals(fixedInstant.toEpochMilli(), parsed.getMostSignificantBits() >>> 16);
            assertTrue(id.compareTo(previous) > 0, "Expected strictly increasing UUIDv7: " + previous + " < " + id);
            previous = id;
        }
    }

    @Test
    void runtimeTickPrioritizesOldestWorkflowAcrossStepsToMinimizeInFlightLatency() throws Exception {
        var executed = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var allDone = new java.util.concurrent.CountDownLatch(4);
        var def = new WorkflowDefinition("fifo", sequence("root", task("a", "step-a"), task("b", "step-b")), 1);
        handlers.register("step-a", ctx -> {
            executed.add(ctx.workflowId() + ":a");
            allDone.countDown();
            return TaskResult.success();
        });
        handlers.register("step-b", ctx -> {
            executed.add(ctx.workflowId() + ":b");
            allDone.countDown();
            return TaskResult.success();
        });
        String first = engine.submit(def);
        String second = engine.submit(def);
        store.expiredOnly = true;
        try (var runtime = new WorkflowRuntime(engine, "pod", 1, error -> fail(error))) {
            runtime.start(Duration.ofMillis(20));
            assertTrue(allDone.await(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        // Monotonic UUIDv7 ordering completes the oldest workflow end-to-end before starting newer ones.
        assertEquals(List.of(first + ":a", first + ":b", second + ":a", second + ":b"), executed);
    }

    @Test
    void runtimeChainsConsecutiveReadyStepsOnSameWorkerWithoutExtraCandidateScans() throws Exception {
        var executed = new java.util.concurrent.CopyOnWriteArrayList<String>();
        var allDone = new java.util.concurrent.CountDownLatch(5);
        var def = new WorkflowDefinition("chain", sequence("root",
                task("s1", "s1"), task("s2", "s2"), task("s3", "s3"), task("s4", "s4"), task("s5", "s5")), 1);
        for (var code : List.of("s1", "s2", "s3", "s4", "s5")) {
            handlers.register(code, ctx -> {
                executed.add(code);
                allDone.countDown();
                return TaskResult.success();
            });
        }
        String id = engine.submit(def);
        store.expiredOnly = true;
        store.candidateScans.set(0);
        try (var runtime = new WorkflowRuntime(engine, "pod", 1, error -> fail(error))) {
            runtime.start(Duration.ofSeconds(10));
            assertTrue(allDone.await(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(SUCCEEDED, store.read(id).workflow().status());
        assertEquals(List.of("s1", "s2", "s3", "s4", "s5"), executed);
        // Only the initial dispatch scan (plus at most one post-completion wakeUp scan) should occur, not 5+.
        assertTrue(store.candidateScans.get() <= 2,
                "Expected chained execution to avoid per-step candidate scans, got " + store.candidateScans.get());
    }

    @Test
    void runtimeChainingStillAllowsParallelBranchesToRunConcurrently() throws Exception {
        var bothRunning = new java.util.concurrent.CountDownLatch(2);
        var def = new WorkflowDefinition("parallel-chain",
                parallel("root", task("a", "barrier"), task("b", "barrier")), 2);
        handlers.register("barrier", ctx -> {
            bothRunning.countDown();
            try {
                assertTrue(bothRunning.await(5, java.util.concurrent.TimeUnit.SECONDS),
                        "Parallel branches must execute concurrently across slots");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail(e);
            }
            return TaskResult.success();
        });
        String id = engine.submit(def);
        store.expiredOnly = true;
        try (var runtime = new WorkflowRuntime(engine, "pod", 2, error -> fail(error))) {
            runtime.start(Duration.ofMillis(20));
            assertTrue(bothRunning.await(5, java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(SUCCEEDED, store.read(id).workflow().status());
    }

    @Test
    void readOnlyQueryFacadeDelegatesWaitingTasksCheckpointsAndOpenWork() {
        var store = new Memory();
        var handlers = new Handlers();
        handlers.register("wait", ctx -> {
            ctx.saveCheckpoint("cp-order");
            return TaskResult.await("EXT", "ref-1", Duration.ofSeconds(60));
        });
        var engine = new WorkflowEngine(store, store, handlers, clock, Duration.ofSeconds(30));
        var id = engine.submit(new WorkflowDefinition("ext", sequence("root", task("step", "wait")), 1));
        assertEquals(new WorkflowOpenWork(1, 1), engine.openWork());
        assertTrue(engine.dispatch("w1"));
        var waiting = engine.waitingExternalTasks("EXT", "", 10);
        assertEquals(1, waiting.size());
        var target = waiting.getFirst();
        assertEquals(id, target.workflowId());
        assertEquals("step", target.taskKey());
        assertEquals("ref-1", target.externalReference());
        assertEquals(Optional.of(target), engine.findExternalTask(target.taskId()));
        assertEquals(Optional.of("cp-order"), engine.findTaskCheckpoint(target.taskId()));
        assertEquals(new WorkflowOpenWork(1, 1), engine.openWork());
    }

    @Test
    void executionChecksTaskLeaseViaStoreRequireCurrentWithoutReloadingSnapshot() {
        var store = new Memory();
        var handlers = new Handlers();
        var nestedLocalCheck = new java.util.concurrent.atomic.AtomicBoolean(false);
        handlers.register("local", ctx -> {
            nestedLocalCheck.set(store.nestedTransactions.get() > 0);
            return TaskResult.success();
        });
        handlers.register("remote", ctx -> {
            ctx.requireCurrent();
            return TaskResult.success();
        });
        var engine = new WorkflowEngine(store, store, handlers, clock, Duration.ofSeconds(30));
        var localPolicy = new TaskPolicy(TaskTransactionMode.LOCAL, ReplayPolicy.FORBID_REPLAY,
                1, Duration.ofSeconds(1), false, Duration.ofSeconds(30));
        var remotePolicy = new TaskPolicy(TaskTransactionMode.INDEPENDENT, ReplayPolicy.FORBID_REPLAY,
                1, Duration.ofSeconds(1), false, Duration.ofSeconds(30));
        var def = new WorkflowDefinition("lease-check",
                sequence("root", task("localStep", "local").withPolicy(localPolicy),
                        task("remoteStep", "remote").withPolicy(remotePolicy)),
                1);
        var id = engine.submit(def);

        store.finds.set(0);
        store.requireCurrentCalls.set(0);
        store.nestedTransactions.set(0);
        assertTrue(engine.dispatch("w1"));
        assertFalse(nestedLocalCheck.get(),
                "LOCAL step initial lease check should reuse the step transaction instead of nesting REQUIRES_NEW");
        assertTrue(engine.dispatch("w1"));
        assertEquals(SUCCEEDED, store.read(id).workflow().status());
        assertEquals(0, store.finds.get(),
                "Step execution must validate leases via store.requireCurrent() without reloading full snapshots");
        assertEquals(3, store.requireCurrentCalls.get());
    }

    static class Memory implements WorkflowStore, TransactionRunner {
        Map<String, WorkflowSnapshot> data = new HashMap<>();
        final ThreadLocal<Boolean> active = ThreadLocal.withInitial(() -> false);
        volatile boolean expiredOnly;
        final AtomicInteger locks = new AtomicInteger();
        final AtomicInteger finds = new AtomicInteger();
        final AtomicInteger requireCurrentCalls = new AtomicInteger();
        final AtomicInteger nestedTransactions = new AtomicInteger();
        final AtomicInteger candidateScans = new AtomicInteger();
        Runnable rollback = () -> {};

        boolean active() { return active.get(); }
        synchronized WorkflowSnapshot read(String id) { return Optional.ofNullable(data.get(id)).orElseThrow(); }
        public synchronized Optional<WorkflowSnapshot> find(String id) {
            finds.incrementAndGet();
            return Optional.ofNullable(data.get(id));
        }
        public synchronized void requireCurrent(String workflowId, String taskKey, String taskId,
                                                String attemptId, String worker, Instant now) {
            requireCurrentCalls.incrementAndGet();
            var task = Optional.ofNullable(data.get(workflowId)).orElseThrow().tasks().get(taskKey);
            if (task == null || !taskId.equals(task.id())) throw new java.util.NoSuchElementException(taskKey);
            task.requireCurrent(attemptId, worker, now);
        }
        public synchronized Optional<WorkflowSnapshot> lock(String id) {
            locks.incrementAndGet();
            return Optional.ofNullable(data.get(id));
        }
        public synchronized List<String> candidates(Instant now, String after, int limit) {
            candidateScans.incrementAndGet();
            return data.values().stream()
                    .filter(s -> s.workflow().status() == WAITING || s.workflow().status() == RUNNING)
                    .map(s -> s.workflow().id())
                    .filter(k -> k.compareTo(after) > 0)
                    .sorted().limit(limit).toList();
        }
        public synchronized List<String> expiredCandidates(Instant now, String after, int limit) {
            if (expiredOnly) {
                return data.values().stream()
                        .filter(s -> s.workflow().id().compareTo(after) > 0)
                        .filter(s -> s.workflow().status() == RUNNING)
                        .filter(s -> s.tasks().values().stream().anyMatch(t -> t.status().active() && t.due(now)))
                        .map(s -> s.workflow().id())
                        .sorted().limit(limit).toList();
            }
            return candidates(now, after, limit);
        }
        public synchronized void insert(WorkflowSnapshot next) { assertNull(data.put(next.workflow().id(), next)); }
        public synchronized void update(WorkflowSnapshot next) {
            assertEquals(read(next.workflow().id()).version() + 1, next.version());
            data.put(next.workflow().id(), next);
        }
        public synchronized List<WaitingExternalTask> waitingExternalTasks(String externalSystem, String afterTaskId, int limit) {
            return data.values().stream()
                    .flatMap(s -> s.tasks().values().stream()
                            .filter(t -> t.status() == TaskStatus.WAITING_ASYNC && externalSystem.equals(t.system()))
                            .filter(t -> t.id().compareTo(afterTaskId) > 0)
                            .map(t -> new WaitingExternalTask(t.id(), s.workflow().id(), t.step().key(),
                                    t.system(), t.reference(), t.attempts().isEmpty() ? "" : t.latest().id(), t.deadline())))
                    .sorted(java.util.Comparator.comparing(WaitingExternalTask::taskId))
                    .limit(limit).toList();
        }
        public synchronized Optional<WaitingExternalTask> findExternalTask(String taskId) {
            return data.values().stream()
                    .flatMap(s -> s.tasks().values().stream()
                            .filter(t -> taskId.equals(t.id()))
                            .map(t -> new WaitingExternalTask(t.id(), s.workflow().id(), t.step().key(),
                                    t.system(), t.reference(), t.attempts().isEmpty() ? "" : t.latest().id(), t.deadline())))
                    .findFirst();
        }
        public synchronized Optional<String> findTaskCheckpoint(String taskId) {
            return data.values().stream()
                    .flatMap(s -> s.tasks().values().stream())
                    .filter(t -> taskId.equals(t.id()))
                    .map(Task::checkpoint)
                    .filter(cp -> !cp.isEmpty())
                    .findFirst();
        }
        public synchronized WorkflowOpenWork openWork() {
            long stages = data.values().stream()
                    .flatMap(s -> s.workflow().stages().values().stream())
                    .filter(st -> st.status() == StageStatus.WAITING || st.status() == StageStatus.RUNNING)
                    .count();
            long tasks = data.values().stream()
                    .flatMap(s -> s.tasks().values().stream())
                    .filter(t -> t.status() == TaskStatus.WAITING || t.status() == TaskStatus.RUNNING
                            || t.status() == TaskStatus.RETRY_WAIT || t.status() == TaskStatus.WAITING_ASYNC)
                    .count();
            return new WorkflowOpenWork(stages, tasks);
        }

        public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
            if (options.readOnly()) {
                throw new UnsupportedOperationException("JTA runtimes do not support readOnly transaction options");
            }
            boolean transactional = options.propagation()
                    != io.huahill.jfoundry.application.transaction.TransactionPropagation.NOT_SUPPORTED;
            if (!transactional) {
                boolean previous = active.get();
                active.set(false);
                try {
                    return callback.execute();
                } finally {
                    active.set(previous);
                }
            }
            synchronized (this) {
                boolean previous = active.get();
                if (previous) nestedTransactions.incrementAndGet();
                var original = Map.copyOf(data);
                active.set(true);
                try {
                    return callback.execute();
                } catch (RuntimeException ex) {
                    data = new HashMap<>(original);
                    rollback.run();
                    throw ex;
                } finally {
                    active.set(previous);
                }
            }
        }
    }
}
