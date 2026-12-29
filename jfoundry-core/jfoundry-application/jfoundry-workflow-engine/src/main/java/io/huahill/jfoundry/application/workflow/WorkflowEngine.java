package io.huahill.jfoundry.application.workflow;

import org.jmolecules.event.types.DomainEvent;

import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.domain.identifier.UuidV7;
import io.huahill.jfoundry.domain.workflow.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import static io.huahill.jfoundry.application.transaction.TransactionPropagation.*;
import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.TaskTransactionMode.LOCAL;
import static io.huahill.jfoundry.domain.workflow.WorkflowStatus.*;

/// Embedded command facade. Dispatch and reconciliation are driven by the runtime.
public final class WorkflowEngine {
    /// Reserved context key used to propagate W3C traceparent across asynchronous persistence boundaries.
    public static final ContextKey<String> TRACEPARENT_KEY = ContextKey.stringKey("_jfoundry.traceparent");

    private static final TransactionOptions READ_ONLY =
            TransactionOptions.builder().readOnly(true).propagation(REQUIRED).build();
    private static final TransactionOptions SHORT = TransactionOptions.builder().propagation(REQUIRES_NEW).build();
    private static final TransactionOptions OUTSIDE = TransactionOptions.builder().propagation(NOT_SUPPORTED).build();
    private static final int MAX_TRANSIENT_ATTEMPTS = 3;
    private static final long BASE_RETRY_BACKOFF_MS = 15L;
    private final WorkflowStore store;
    private final TransactionRunner transactions;
    private final Handlers handlers;
    private final Clock clock;
    private final Duration lease;
    private final Consumer<List<? extends DomainEvent>> publish;
    private final WorkflowObservation observation;
    private final UuidV7.Generator ids;

    public WorkflowEngine(WorkflowStore store, TransactionRunner transactions, Handlers handlers,
                          Clock clock, Duration lease) {
        this(store, transactions, handlers, clock, lease, events -> {}, WorkflowObservation.NOOP);
    }

    public WorkflowEngine(WorkflowStore store, TransactionRunner transactions, Handlers handlers,
                          Clock clock, Duration lease, WorkflowEvents events) {
        this(store, transactions, handlers, clock, lease, events::publish, WorkflowObservation.NOOP);
    }

    public WorkflowEngine(WorkflowStore store, TransactionRunner transactions, Handlers handlers,
                          Clock clock, Duration lease, WorkflowEvents events, WorkflowObservation observation) {
        this(store, transactions, handlers, clock, lease, events::publish, observation);
    }

    private WorkflowEngine(WorkflowStore store, TransactionRunner transactions, Handlers handlers,
                           Clock clock, Duration lease, Consumer<List<? extends DomainEvent>> publish,
                           WorkflowObservation observation) {
        this.store = Objects.requireNonNull(store);
        this.transactions = Objects.requireNonNull(transactions);
        this.handlers = Objects.requireNonNull(handlers);
        this.clock = Objects.requireNonNull(clock);
        this.ids = UuidV7.withClock(this.clock);
        if (!lease.isPositive()) throw new IllegalArgumentException("Non-positive lease");
        this.lease = lease;
        this.publish = publish;
        this.observation = Objects.requireNonNull(observation);
    }

    public String submit(WorkflowDefinition definition) {
        return submit(definition, WorkflowContext.empty());
    }

    public String submit(WorkflowDefinition definition, WorkflowContext initial) {
        handlers.validate(definition);
        return observation.observeOperation("jfoundry.workflow.submit", definition.code(), () -> {
            var enriched = initial;
            if (!enriched.encoded().containsKey(TRACEPARENT_KEY.name())) {
                var traceParent = observation.currentTraceParent().map(String::strip).filter(s -> !s.isEmpty());
                if (traceParent.isPresent()) {
                    enriched = enriched.with(TRACEPARENT_KEY, traceParent.get());
                }
            }
            var initialContext = enriched;
            return transactions.call(() -> {
                var workflow = Workflow.submit(ids.nextString(), definition, initialContext);
                var snapshot = WorkflowRevision.create(workflow, clock.instant());
                store.insert(snapshot);
                publish.accept(snapshot.events());
                return workflow.id();
            });
        });
    }

    public Optional<WorkflowSnapshot> find(String id) {
        return transactions.call(READ_ONLY, () -> store.find(id));
    }

    /// Lists waiting asynchronous tasks for an external system after the given taskId cursor.
    public List<WaitingExternalTask> waitingExternalTasks(String externalSystem, String afterTaskId, int limit) {
        Objects.requireNonNull(externalSystem, "externalSystem must not be null");
        Objects.requireNonNull(afterTaskId, "afterTaskId must not be null");
        if (limit <= 0) throw new IllegalArgumentException("Invalid page size");
        return transactions.call(READ_ONLY, () -> store.waitingExternalTasks(externalSystem, afterTaskId, limit));
    }

    /// Looks up external wait routing metadata for one task identifier.
    public Optional<WaitingExternalTask> findExternalTask(String taskId) {
        Objects.requireNonNull(taskId, "taskId must not be null");
        return transactions.call(READ_ONLY, () -> store.findExternalTask(taskId));
    }

    /// Reads the persisted checkpoint of one task when present.
    public Optional<String> findTaskCheckpoint(String taskId) {
        Objects.requireNonNull(taskId, "taskId must not be null");
        return transactions.call(READ_ONLY, () -> store.findTaskCheckpoint(taskId));
    }

    /// Counts non-terminal stages and tasks currently open in the workflow store.
    public WorkflowOpenWork openWork() {
        return transactions.call(READ_ONLY, store::openWork);
    }

    public List<String> unavailableHandlers(String id) {
        return find(id).orElseThrow().workflow().definition().tasks().stream()
                .map(WorkflowDefinition.Step::handler).filter(code -> handlers.find(code).isEmpty())
                .distinct().toList();
    }

    Duration leaseDuration() { return lease; }

    public void withdraw(String id) {
        edit(id, revision -> {
            revision.workflow = revision.workflow.withdraw();
            revision.event(WorkflowEvent.Kind.CANCEL_REQUESTED, clock.instant());
            revision.tasks.replaceAll((key, task) -> task.cancel(CancellationReason.WORKFLOW_CANCELLED));
            revision.event(WorkflowEvent.Kind.CANCELLED, clock.instant());
        });
    }

    public void abandon(String id) {
        edit(id, revision -> {
            revision.workflow = revision.workflow.abandon();
            revision.event(WorkflowEvent.Kind.CANCELLED, clock.instant());
        });
    }

    public void resume(String id, Map<String, Recovery> evidence) {
        edit(id, revision -> revision.resume(evidence, clock.instant()));
    }

    private void edit(String id, Consumer<WorkflowRevision> action) {
        transactions.run(() -> {
            var revision = locked(id);
            action.accept(revision);
            save(revision);
        });
    }

    private WorkflowRevision locked(String id) {
        return new WorkflowRevision(store.lock(id).orElseThrow());
    }

    private void save(WorkflowRevision revision) {
        store.update(revision.previous(), revision.snapshot());
        publish.accept(revision.changes(clock.instant()));
    }

    /// Arm, disarm (Instant.MAX) or retarget a still-current asynchronous wait.
    public SignalResult reviseWait(String id, String key, String token, String expectedReference,
                                   String target, Instant until) {
        return transactions.call(() -> {
            var found = store.lock(id);
            if (found.isEmpty()) return SignalResult.NOT_FOUND;
            var revision = new WorkflowRevision(found.get());
            var task = revision.tasks.get(key);
            if (task == null) return SignalResult.NOT_FOUND;
            var now = clock.instant();
            if (task.status() != TaskStatus.WAITING_ASYNC || !task.latest().id().equals(token)
                    || task.due(now) || !task.reference().equals(expectedReference)) return SignalResult.STALE;
            revision.tasks.put(key, task.reviseWait(token, now, target, until));
            save(revision);
            return SignalResult.ACCEPTED;
        });
    }

    public SignalResult signal(String id, String key, String token, TaskStatus outcome, String detail) {
        return signal(id, key, token, "", outcome, detail);
    }

    /// Use the observed reference when a polling integration can retarget its remote job.
    public SignalResult signal(String id, String key, String token, String reference, TaskStatus outcome, String detail) {
        return transactions.call(() -> {
            var found = store.lock(id);
            if (found.isEmpty()) return SignalResult.NOT_FOUND;
            var revision = new WorkflowRevision(found.get());
            var task = revision.tasks.get(key);
            if (task == null) return SignalResult.NOT_FOUND;
            if (task.attempts().isEmpty()) return task.status() == TaskStatus.WAITING
                    ? SignalResult.NOT_READY : SignalResult.STALE;
            if (!task.latest().id().equals(token)) return SignalResult.STALE;
            if (task.status() == TaskStatus.RUNNING) return SignalResult.NOT_READY;
            if (!reference.isEmpty() && !task.reference().equals(reference)) return SignalResult.STALE;
            if (task.status() != TaskStatus.WAITING_ASYNC) {
                return task.status() == outcome && task.latest().outcome() == outcome
                        && task.latest().detail().equals(detail) && !task.reference().isEmpty()
                        ? SignalResult.ALREADY_APPLIED : SignalResult.STALE;
            }
            var now = clock.instant();
            if (task.due(now)) return SignalResult.STALE;
            revision.tasks.put(key, task.signal(token, outcome, now, detail));
            revision.advance(WorkflowContext.empty(), now);
            save(revision);
            return SignalResult.ACCEPTED;
        });
    }

    private boolean scan(Predicate<String> visit) {
        return scanPages((now, after, limit) -> store.candidates(now, after, limit), visit);
    }

    private boolean scanExpired(Predicate<String> visit) {
        return scanPages((now, after, limit) -> store.expiredCandidates(now, after, limit), visit);
    }

    @FunctionalInterface
    private interface CandidatePage {
        List<String> fetch(Instant now, String after, int limit);
    }

    private boolean scanPages(CandidatePage source, Predicate<String> visit) {
        String cursor = "";
        while (true) {
            var after = cursor;
            var page = retryTransient(() -> transactions.call(SHORT, () -> source.fetch(clock.instant(), after, 64)));
            for (var id : page) if (visit.test(id)) return true;
            if (page.size() < 64) return false;
            cursor = page.getLast();
        }
    }

    List<String> claimableCandidates(String after, int limit) {
        int pageSize = Math.max(limit, 64);
        return retryTransient(() -> transactions.call(SHORT, () -> store.candidates(clock.instant(), after, pageSize)));
    }

    boolean dispatch(String worker) {
        return dispatch(worker, claim -> () -> {});
    }

    boolean dispatch(String worker, Heartbeats heartbeats) {
        return scan(id -> dispatchWorkflow(id, worker, heartbeats, () -> {}).progressed());
    }

    record StepOutcome(boolean progressed, boolean moreReady) {
        static final StepOutcome IDLE = new StepOutcome(false, false);
    }

    StepOutcome dispatchWorkflow(String id, String worker, Heartbeats heartbeats, Runnable afterClaim) {
        Dispatch step;
        try {
            step = retryTransient(() -> transactions.call(SHORT, () -> claim(id, worker)));
        } finally {
            afterClaim.run();
        }
        if (step.claim().isPresent()) {
            var claim = step.claim().get();
            var stop = heartbeats.start(claim);
            boolean moreReady;
            try {
                moreReady = execute(claim);
            } finally {
                stop.run();
            }
            return new StepOutcome(true, moreReady);
        }
        return step.progress() ? new StepOutcome(true, step.moreReady()) : StepOutcome.IDLE;
    }

    private record Dispatch(boolean progress, boolean moreReady, Optional<Claim> claim) {
        static Dispatch idle() { return new Dispatch(false, false, Optional.empty()); }
        static Dispatch settled(boolean moreReady) { return new Dispatch(true, moreReady, Optional.empty()); }
    }

    private Dispatch claim(String id, String worker) {
        var found = store.tryLock(id);
        if (found.isEmpty()) return Dispatch.idle();
        var revision = new WorkflowRevision(found.get());
        var workflow = revision.workflow;
        if (workflow.status() != WAITING && workflow.status() != RUNNING) return Dispatch.idle();
        var definition = workflow.definition();
        if (revision.tasks.values().stream().filter(t -> t.status() == TaskStatus.RUNNING).count()
                >= definition.maxParallelism()) return Dispatch.idle();
        var now = clock.instant();
        revision.start(now);
        for (var key : revision.workflow.evaluate(revision.statuses()).ready()) {
            var task = revision.tasks.get(key);
            if (!task.due(now)) continue;
            var path = WorkflowRevision.path(definition.root(), key);
            if (!path.stream().allMatch(handlers::supports)) continue;
            var attempt = ids.nextString();
            boolean matches;
            try {
                matches = revision.matches(path, handlers);
            } catch (RuntimeException failure) {
                var failed = task.claim(attempt, worker, now, lease)
                        .fail(attempt, worker, now, "CONDITION_FAILED", false, OutcomeCertainty.CONFIRMED);
                revision.tasks.put(key, failed);
                revision.advance(WorkflowContext.empty(), now);
                save(revision);
                return Dispatch.settled(hasImmediatelyReadyTask(revision, now));
            }
            if (!matches) {
                revision.advance(WorkflowContext.empty(), now);
                save(revision);
                return Dispatch.settled(hasImmediatelyReadyTask(revision, now));
            }
            var claimed = task.claim(attempt, worker, now, lease);
            revision.tasks.put(key, claimed);
            revision.advance(WorkflowContext.empty(), now);
            save(revision);
            return new Dispatch(true, false, Optional.of(new Claim(id, definition.code(),
                    path.get(path.size() - 2).key(), claimed, workflow.context(), workflow.round())));
        }
        return Dispatch.idle();
    }

    @FunctionalInterface
    interface Heartbeats { Runnable start(Claim claim); }

    record Claim(String workflowId, String workflowCode, String stageId, Task task, WorkflowContext context, int round) {
        String key() { return task.step().key(); }
        String attempt() { return task.latest().id(); }
        String worker() { return task.latest().worker(); }
    }

    private boolean execute(Claim claim) {
        var context = new Execution(claim);
        var handlerCode = claim.task.step().handler();
        var handler = handlers.find(handlerCode).orElseThrow();
        var parentTraceParent = claim.context.encoded().getOrDefault(TRACEPARENT_KEY.name(), "");
        if (claim.task.step().policy().transactionMode() == LOCAL) {
            try {
                return transactions.call(SHORT, () -> {
                    context.requireCurrent();
                    TaskResult result;
                    try {
                        result = observation.observeTask(claim.workflowCode, claim.key(), handlerCode,
                                parentTraceParent, () -> Objects.requireNonNull(handler.execute(context)));
                    } catch (RuntimeException error) {
                        throw new BusinessFailure(TaskResult.failure("LOCAL_HANDLER_FAILED"), error);
                    }
                    if (result instanceof TaskResult.Failure failure) throw new BusinessFailure(failure);
                    if (!(result instanceof TaskResult.Success)) {
                        throw new BusinessFailure(TaskResult.failure("LOCAL_REQUIRES_SYNCHRONOUS_RESULT"));
                    }
                    try {
                        return settle(claim, result);
                    } catch (RuntimeException failure) {
                        // The callback has not returned, so this is a rollback, not an ambiguous commit.
                        throw new BusinessFailure(TaskResult.failure("LOCAL_SETTLEMENT_FAILED"), failure);
                    }
                });
            } catch (BusinessFailure failure) {
                return retryTransient(() -> transactions.call(SHORT, () -> settle(claim, failure.result)));
            }
        }

        var result = transactions.call(OUTSIDE, () -> {
            context.requireCurrent();
            try {
                return observation.observeTask(claim.workflowCode, claim.key(), handlerCode,
                        parentTraceParent, () -> Objects.requireNonNull(handler.execute(context)));
            } catch (RuntimeException failure) {
                return new TaskResult.Failure("EXECUTION_UNCONFIRMED", true, OutcomeCertainty.UNKNOWN);
            }
        });
        return retryTransient(() -> transactions.call(SHORT, () -> settle(claim, result)));
    }

    private static final class BusinessFailure extends RuntimeException {
        final TaskResult.Failure result;
        BusinessFailure(TaskResult.Failure result) {
            super(result.code());
            this.result = result;
        }

        BusinessFailure(TaskResult.Failure result, RuntimeException cause) {
            super(result.code(), cause);
            this.result = result;
        }
    }

    private boolean settle(Claim claim, TaskResult result) {
        var revision = locked(claim.workflowId());
        var current = revision.tasks.get(claim.key());
        var now = clock.instant();
        var next = switch (result) {
            case TaskResult.Success success -> current.succeed(claim.attempt(), claim.worker(), now);
            case TaskResult.Failure failure -> current.fail(claim.attempt(), claim.worker(), now, failure.code(),
                    failure.retryable(), failure.certainty());
            case TaskResult.Await wait -> current.await(claim.attempt(), claim.worker(), now,
                    wait.system(), wait.reference(), wait.timeout());
        };
        revision.tasks.put(claim.key(), next);
        revision.advance(result instanceof TaskResult.Success success ? success.outputs() : WorkflowContext.empty(), now);
        save(revision);
        return hasImmediatelyReadyTask(revision, now);
    }

    private boolean hasImmediatelyReadyTask(WorkflowRevision revision, Instant now) {
        var workflow = revision.workflow;
        if (workflow.status() != WAITING && workflow.status() != RUNNING) return false;
        if (revision.tasks.values().stream().filter(t -> t.status() == TaskStatus.RUNNING).count()
                >= workflow.definition().maxParallelism()) return false;
        for (var key : workflow.evaluate(revision.statuses()).ready()) {
            var task = revision.tasks.get(key);
            if (task != null && task.due(now)) return true;
        }
        return false;
    }

    boolean recoverExpired() {
        return scanExpired(id -> retryTransient(() -> transactions.call(SHORT, () -> {
            var found = store.tryLock(id);
            if (found.isEmpty()) return false;
            var revision = new WorkflowRevision(found.get());
            if (revision.workflow.status() != RUNNING) return false;
            var now = clock.instant();
            for (var task : revision.tasks.values()) {
                if (task.status().active() && task.due(now)) {
                    revision.tasks.put(task.step().key(), task.expire(now));
                    revision.advance(WorkflowContext.empty(), now);
                    save(revision);
                    return true;
                }
            }
            return false;
        })));
    }

    void renew(Claim claim) {
        changeAttempt(claim, task -> task.renew(claim.attempt(), claim.worker(), clock.instant(), lease));
    }

    private Task changeAttempt(Claim claim, UnaryOperator<Task> update) {
        return retryTransient(() -> transactions.call(SHORT, () -> {
            var revision = locked(claim.workflowId());
            var changed = update.apply(revision.tasks.get(claim.key()));
            revision.tasks.put(claim.key(), changed);
            save(revision);
            return changed;
        }));
    }

    private static <T> T retryTransient(Supplier<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return action.get();
            } catch (RuntimeException failure) {
                if (attempt >= MAX_TRANSIENT_ATTEMPTS || !isTransient(failure)) {
                    throw failure;
                }
                sleepBeforeRetry(attempt);
            }
        }
    }

    private static boolean isTransient(Throwable failure) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof TransientWorkflowStoreException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static void sleepBeforeRetry(int attempt) {
        long delayMs = BASE_RETRY_BACKOFF_MS * (1L << (attempt - 1))
                + ThreadLocalRandom.current().nextLong(BASE_RETRY_BACKOFF_MS);
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private final class Execution implements TaskContext {
        private final Claim claim;
        private String checkpoint;

        Execution(Claim claim) {
            this.claim = claim;
            checkpoint = claim.task.checkpoint();
        }

        public String workflowId() { return claim.workflowId; }
        public int round() { return claim.round; }
        public String taskId() { return claim.task.id(); }
        public String stageId() { return claim.stageId; }
        public String attemptId() { return claim.attempt(); }
        public WorkflowContext context() { return claim.context; }
        public <T> T input(ContextCodec<T> codec) { return codec.decode(claim.task.step().input()); }
        public Optional<String> checkpoint() { return Optional.of(checkpoint).filter(s -> !s.isEmpty()); }
        public Optional<String> externalSystem() {
            return Optional.of(claim.task.system()).filter(s -> !s.isEmpty());
        }
        public Optional<String> externalReference() {
            return Optional.of(claim.task.reference()).filter(s -> !s.isEmpty());
        }
        public void saveCheckpoint(String value) {
            checkpoint = changeAttempt(claim, task -> task.checkpoint(attemptId(), claim.worker(), clock.instant(), value))
                    .checkpoint();
        }
        public void requireCurrent() {
            transactions.run(SHORT, () -> store.find(workflowId()).orElseThrow().tasks().get(claim.key())
                    .requireCurrent(attemptId(), claim.worker(), clock.instant()));
        }
    }
}
