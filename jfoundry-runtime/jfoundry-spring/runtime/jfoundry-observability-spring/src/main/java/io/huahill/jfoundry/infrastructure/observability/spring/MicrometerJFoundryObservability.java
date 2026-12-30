package io.huahill.jfoundry.infrastructure.observability.spring;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.huahill.jfoundry.application.inbox.InboxExecutionResult;
import io.huahill.jfoundry.application.inbox.InboxMessageProcessor;
import io.huahill.jfoundry.application.lock.LockCallback;
import io.huahill.jfoundry.application.lock.LockExecutor;
import io.huahill.jfoundry.application.lock.LockKey;
import io.huahill.jfoundry.application.lock.LockOptions;
import io.huahill.jfoundry.application.outbox.OutboxDispatcher;
import io.huahill.jfoundry.application.outbox.OutboxRecorder;
import io.huahill.jfoundry.application.workflow.WaitingExternalTask;
import io.huahill.jfoundry.application.workflow.WorkflowObservation;
import io.huahill.jfoundry.application.workflow.WorkflowOpenWork;
import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.application.workflow.WorkflowStore;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/// Micrometer Observation decorators for framework operations in Spring applications.
/// <p>
/// The hosting application configures Observation handlers, including metrics and tracing bridges.
/// These decorators record only bounded operation and outcome tags.
public final class MicrometerJFoundryObservability {

    private static final String OPERATION_TAG = "jfoundry.operation";
    private static final String OUTCOME_TAG = "jfoundry.outcome";
    private static final String WORKFLOW_CODE_TAG = "jfoundry.workflow.code";
    private static final String WORKFLOW_HANDLER_TAG = "jfoundry.workflow.handler";
    static final String OUTBOX_PERSIST = "jfoundry.outbox.persist";
    static final String OUTBOX_DISPATCH = "jfoundry.outbox.dispatch";
    static final String INBOX_PROCESS = "jfoundry.inbox.process";
    static final String LOCK_ACQUIRE = "jfoundry.lock.acquire";
    static final String WORKFLOW_STORE_FIND = "jfoundry.workflow.store.find";
    static final String WORKFLOW_STORE_LOCK = "jfoundry.workflow.store.lock";
    static final String WORKFLOW_STORE_CANDIDATES = "jfoundry.workflow.store.candidates";
    static final String WORKFLOW_STORE_INSERT = "jfoundry.workflow.store.insert";
    static final String WORKFLOW_STORE_UPDATE = "jfoundry.workflow.store.update";
    static final String WORKFLOW_TASK_EXECUTE = "jfoundry.workflow.task.execute";
    static final String SUCCESS = "success";
    static final String ERROR = "error";

    private final ObservationRegistry observationRegistry;

    public MicrometerJFoundryObservability(ObservationRegistry observationRegistry) {
        this.observationRegistry = Objects.requireNonNull(observationRegistry, "observationRegistry must not be null");
    }

    /// Returns an Outbox recorder that instruments append operations.
    public OutboxRecorder observe(OutboxRecorder delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return new ObservedOutboxRecorder(delegate);
    }

    /// Returns an Outbox dispatch service decorator.
    public OutboxDispatcher observe(OutboxDispatcher delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return new ObservedOutboxDispatcher(delegate);
    }

    /// Returns an Inbox processor that instruments delivery processing.
    public InboxMessageProcessor observe(InboxMessageProcessor delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return new ObservedInboxMessageProcessor(delegate);
    }

    /// Returns a lock executor that instruments lock acquisition and callback execution.
    public LockExecutor observe(LockExecutor delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return new ObservedLockExecutor(delegate);
    }

    /// Returns a workflow store decorator that instruments workflow persistence operations.
    public WorkflowStore observe(WorkflowStore delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return new ObservedWorkflowStore(delegate);
    }

    /// Returns a Micrometer Observation hook for workflow submission and asynchronous task execution.
    public WorkflowObservation workflowObservation() {
        return new MicrometerWorkflowObservation();
    }

    ObservationRegistry observationRegistry() {
        return observationRegistry;
    }

    <T, E extends Throwable> T observe(String operation, Function<T, String> outcome, CheckedSupplier<T, E> action)
            throws E {
        Observation observation = Observation.createNotStarted(operation, observationRegistry)
                .lowCardinalityKeyValue(OPERATION_TAG, operation)
                .start();
        try (Observation.Scope ignored = observation.openScope()) {
            T result = action.get();
            observation.lowCardinalityKeyValue(OUTCOME_TAG, outcome.apply(result));
            return result;
        } catch (Throwable exception) {
            observation.lowCardinalityKeyValue(OUTCOME_TAG, ERROR);
            return rethrow(exception);
        } finally {
            observation.stop();
        }
    }

    static String inboxOutcome(InboxExecutionResult result) {
        return result.name().toLowerCase(Locale.ROOT);
    }

    @SuppressWarnings("unchecked")
    private static <T, E extends Throwable> T rethrow(Throwable exception) throws E {
        throw (E) exception;
    }

    @FunctionalInterface
    interface CheckedSupplier<T, E extends Throwable> {

        T get() throws E;
    }

    private final class ObservedOutboxRecorder implements OutboxRecorder, MicrometerObservedOperation {

        private final OutboxRecorder delegate;

        private ObservedOutboxRecorder(OutboxRecorder delegate) {
            this.delegate = delegate;
        }

        @Override
        public void append(io.huahill.jfoundry.application.outbox.OutboxAppendRequest request) {
            observe(OUTBOX_PERSIST, ignored -> SUCCESS, () -> {
                delegate.append(request);
                return null;
            });
        }
    }

    private final class ObservedOutboxDispatcher implements OutboxDispatcher, MicrometerObservedOperation {

        private final OutboxDispatcher delegate;

        private ObservedOutboxDispatcher(OutboxDispatcher delegate) {
            this.delegate = delegate;
        }

        @Override
        public void dispatch(int batchSize) {
            observe(OUTBOX_DISPATCH, ignored -> SUCCESS, () -> {
                delegate.dispatch(batchSize);
                return null;
            });
        }
    }

    private final class ObservedInboxMessageProcessor implements InboxMessageProcessor, MicrometerObservedOperation {

        private final InboxMessageProcessor delegate;

        private ObservedInboxMessageProcessor(InboxMessageProcessor delegate) {
            this.delegate = delegate;
        }

        @Override
        public InboxExecutionResult executeOnce(String messageId, String consumerName,
                                                io.huahill.jfoundry.application.inbox.InboxHandler handler) {
            return observe(INBOX_PROCESS, MicrometerJFoundryObservability::inboxOutcome,
                    () -> delegate.executeOnce(messageId, consumerName, handler));
        }
    }

    private final class ObservedLockExecutor implements LockExecutor, MicrometerObservedOperation {

        private final LockExecutor delegate;

        private ObservedLockExecutor(LockExecutor delegate) {
            this.delegate = delegate;
        }

        @Override
        public <T> T execute(LockKey key, LockOptions options, LockCallback<T> callback) throws Exception {
            return observe(LOCK_ACQUIRE, ignored -> SUCCESS, () -> delegate.execute(key, options, callback));
        }
    }

    private final class ObservedWorkflowStore implements WorkflowStore, MicrometerObservedOperation {

        private final WorkflowStore delegate;

        private ObservedWorkflowStore(WorkflowStore delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<WorkflowSnapshot> find(String id) {
            return observe(WORKFLOW_STORE_FIND, ignored -> SUCCESS, () -> delegate.find(id));
        }

        @Override
        public Optional<WorkflowSnapshot> lock(String id) {
            return observe(WORKFLOW_STORE_LOCK, ignored -> SUCCESS, () -> delegate.lock(id));
        }

        @Override
        public Optional<WorkflowSnapshot> tryLock(String id) {
            return observe(WORKFLOW_STORE_LOCK, ignored -> SUCCESS, () -> delegate.tryLock(id));
        }

        @Override
        public void requireCurrent(String workflowId, String taskKey, String taskId,
                                   String attemptId, String worker, Instant now) {
            observe(WORKFLOW_STORE_FIND, ignored -> SUCCESS, () -> {
                delegate.requireCurrent(workflowId, taskKey, taskId, attemptId, worker, now);
                return null;
            });
        }

        @Override
        public List<String> candidates(Instant now, String after, int limit) {
            return observe(WORKFLOW_STORE_CANDIDATES, ignored -> SUCCESS,
                    () -> delegate.candidates(now, after, limit));
        }

        @Override
        public List<String> expiredCandidates(Instant now, String after, int limit) {
            return observe(WORKFLOW_STORE_CANDIDATES, ignored -> SUCCESS,
                    () -> delegate.expiredCandidates(now, after, limit));
        }

        @Override
        public void insert(WorkflowSnapshot snapshot) {
            observe(WORKFLOW_STORE_INSERT, ignored -> SUCCESS, () -> {
                delegate.insert(snapshot);
                return null;
            });
        }

        @Override
        public void update(WorkflowSnapshot snapshot) {
            observe(WORKFLOW_STORE_UPDATE, ignored -> SUCCESS, () -> {
                delegate.update(snapshot);
                return null;
            });
        }

        @Override
        public void update(WorkflowSnapshot previous, WorkflowSnapshot next) {
            observe(WORKFLOW_STORE_UPDATE, ignored -> SUCCESS, () -> {
                delegate.update(previous, next);
                return null;
            });
        }

        @Override
        public List<WaitingExternalTask> waitingExternalTasks(String externalSystem, String afterTaskId, int limit) {
            return observe(WORKFLOW_STORE_FIND, ignored -> SUCCESS,
                    () -> delegate.waitingExternalTasks(externalSystem, afterTaskId, limit));
        }

        @Override
        public Optional<WaitingExternalTask> findExternalTask(String taskId) {
            return observe(WORKFLOW_STORE_FIND, ignored -> SUCCESS, () -> delegate.findExternalTask(taskId));
        }

        @Override
        public Optional<String> findTaskCheckpoint(String taskId) {
            return observe(WORKFLOW_STORE_FIND, ignored -> SUCCESS, () -> delegate.findTaskCheckpoint(taskId));
        }

        @Override
        public WorkflowOpenWork openWork() {
            return observe(WORKFLOW_STORE_FIND, ignored -> SUCCESS, delegate::openWork);
        }
    }

    private final class MicrometerWorkflowObservation implements WorkflowObservation {

        @Override
        public <T> T observeOperation(String operation, String workflowCode, Supplier<T> action) {
            Observation observation = Observation.createNotStarted(operation, observationRegistry)
                    .lowCardinalityKeyValue(OPERATION_TAG, operation)
                    .lowCardinalityKeyValue(WORKFLOW_CODE_TAG, workflowCode)
                    .start();
            try (Observation.Scope ignored = observation.openScope()) {
                T result = action.get();
                observation.lowCardinalityKeyValue(OUTCOME_TAG, SUCCESS);
                return result;
            } catch (Throwable exception) {
                observation.lowCardinalityKeyValue(OUTCOME_TAG, ERROR);
                return rethrow(exception);
            } finally {
                observation.stop();
            }
        }

        @Override
        public <T> T observeTask(String workflowCode, String taskKey, String handlerCode,
                                 String parentTraceParent, Supplier<T> action) {
            Observation observation = Observation.createNotStarted(WORKFLOW_TASK_EXECUTE, observationRegistry)
                    .lowCardinalityKeyValue(OPERATION_TAG, WORKFLOW_TASK_EXECUTE)
                    .lowCardinalityKeyValue(WORKFLOW_CODE_TAG, workflowCode)
                    .lowCardinalityKeyValue(WORKFLOW_HANDLER_TAG, handlerCode)
                    .start();
            try (Observation.Scope ignored = observation.openScope()) {
                T result = action.get();
                observation.lowCardinalityKeyValue(OUTCOME_TAG, SUCCESS);
                return result;
            } catch (Throwable exception) {
                observation.lowCardinalityKeyValue(OUTCOME_TAG, ERROR);
                return rethrow(exception);
            } finally {
                observation.stop();
            }
        }
    }
}
