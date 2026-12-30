package io.huahill.jfoundry.infrastructure.observability.otel;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/// Optional OpenTelemetry API decorators for framework operations.
/// <p>
/// The hosting application owns SDK lifecycle, exporters, sampling, and resource attributes. These
/// decorators record only bounded operation and outcome attributes.
public final class OpenTelemetryJFoundryObservability {

    private static final String INSTRUMENTATION_SCOPE = "io.huahill.jfoundry.observability";
    private static final String OPERATION_ATTRIBUTE = "jfoundry.operation";
    private static final String OUTCOME_ATTRIBUTE = "jfoundry.outcome";
    private static final String WORKFLOW_CODE_ATTRIBUTE = "jfoundry.workflow.code";
    private static final String WORKFLOW_HANDLER_ATTRIBUTE = "jfoundry.workflow.handler";
    private static final String OUTBOX_PERSIST = "jfoundry.outbox.persist";
    private static final String OUTBOX_DISPATCH = "jfoundry.outbox.dispatch";
    private static final String INBOX_PROCESS = "jfoundry.inbox.process";
    private static final String LOCK_ACQUIRE = "jfoundry.lock.acquire";
    private static final String WORKFLOW_STORE_FIND = "jfoundry.workflow.store.find";
    private static final String WORKFLOW_STORE_LOCK = "jfoundry.workflow.store.lock";
    private static final String WORKFLOW_STORE_CANDIDATES = "jfoundry.workflow.store.candidates";
    private static final String WORKFLOW_STORE_INSERT = "jfoundry.workflow.store.insert";
    private static final String WORKFLOW_STORE_UPDATE = "jfoundry.workflow.store.update";
    private static final String WORKFLOW_TASK_EXECUTE = "jfoundry.workflow.task.execute";
    private static final String TRACEPARENT_HEADER = "traceparent";
    private static final String SUCCESS = "success";
    private static final String ERROR = "error";

    private static final TextMapGetter<Map<String, String>> MAP_GETTER = new TextMapGetter<>() {
        @Override
        public Iterable<String> keys(Map<String, String> carrier) {
            return carrier.keySet();
        }

        @Override
        public String get(Map<String, String> carrier, String key) {
            return carrier == null ? null : carrier.get(key);
        }
    };

    private final Tracer tracer;
    private final LongCounter operationCounter;

    public OpenTelemetryJFoundryObservability(OpenTelemetry openTelemetry) {
        Objects.requireNonNull(openTelemetry, "openTelemetry must not be null");
        this.tracer = openTelemetry.getTracer(INSTRUMENTATION_SCOPE);
        this.operationCounter = openTelemetry.getMeter(INSTRUMENTATION_SCOPE)
                .counterBuilder("jfoundry.operation.count")
                .setDescription("Framework operation outcomes")
                .build();
    }

    /// Returns an Outbox recorder that instruments append operations.
    public OutboxRecorder observe(OutboxRecorder delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return request -> observeUnchecked(OUTBOX_PERSIST, ignored -> SUCCESS, () -> {
            delegate.append(request);
            return null;
        });
    }

    /// Returns an Outbox dispatch service decorator.
    public OutboxDispatcher observe(OutboxDispatcher delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return batchSize -> observeUnchecked(OUTBOX_DISPATCH, ignored -> SUCCESS, () -> {
            delegate.dispatch(batchSize);
            return null;
        });
    }

    /// Returns an Inbox processor that instruments delivery processing.
    public InboxMessageProcessor observe(InboxMessageProcessor delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return (messageId, consumerName, handler) -> observeUnchecked(INBOX_PROCESS,
                result -> result.name().toLowerCase(),
                () -> delegate.executeOnce(messageId, consumerName, handler));
    }

    /// Returns a lock executor that instruments lock acquisition and callback execution.
    public LockExecutor observe(LockExecutor delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return new LockExecutor() {
            @Override
            public <T> T execute(LockKey key, LockOptions options, LockCallback<T> callback) throws Exception {
                return observeChecked(LOCK_ACQUIRE, ignored -> SUCCESS,
                        () -> delegate.execute(key, options, callback));
            }
        };
    }

    /// Returns a workflow store decorator that instruments workflow persistence operations.
    public WorkflowStore observe(WorkflowStore delegate) {
        Objects.requireNonNull(delegate, "delegate must not be null");
        return new WorkflowStore() {
            @Override
            public Optional<WorkflowSnapshot> find(String id) {
                return observeUnchecked(WORKFLOW_STORE_FIND, ignored -> SUCCESS, () -> delegate.find(id));
            }

            @Override
            public Optional<WorkflowSnapshot> lock(String id) {
                return observeUnchecked(WORKFLOW_STORE_LOCK, ignored -> SUCCESS, () -> delegate.lock(id));
            }

            @Override
            public Optional<WorkflowSnapshot> tryLock(String id) {
                return observeUnchecked(WORKFLOW_STORE_LOCK, ignored -> SUCCESS, () -> delegate.tryLock(id));
            }

            @Override
            public List<String> candidates(Instant now, String after, int limit) {
                return observeUnchecked(WORKFLOW_STORE_CANDIDATES, ignored -> SUCCESS,
                        () -> delegate.candidates(now, after, limit));
            }

            @Override
            public List<String> expiredCandidates(Instant now, String after, int limit) {
                return observeUnchecked(WORKFLOW_STORE_CANDIDATES, ignored -> SUCCESS,
                        () -> delegate.expiredCandidates(now, after, limit));
            }

            @Override
            public void insert(WorkflowSnapshot snapshot) {
                observeUnchecked(WORKFLOW_STORE_INSERT, ignored -> SUCCESS, () -> {
                    delegate.insert(snapshot);
                    return null;
                });
            }

            @Override
            public void update(WorkflowSnapshot snapshot) {
                observeUnchecked(WORKFLOW_STORE_UPDATE, ignored -> SUCCESS, () -> {
                    delegate.update(snapshot);
                    return null;
                });
            }

            @Override
            public void update(WorkflowSnapshot previous, WorkflowSnapshot next) {
                observeUnchecked(WORKFLOW_STORE_UPDATE, ignored -> SUCCESS, () -> {
                    delegate.update(previous, next);
                    return null;
                });
            }

            @Override
            public void requireCurrent(String workflowId, String taskKey, String taskId,
                                       String attemptId, String worker, Instant now) {
                observeUnchecked(WORKFLOW_STORE_FIND, ignored -> SUCCESS, () -> {
                    delegate.requireCurrent(workflowId, taskKey, taskId, attemptId, worker, now);
                    return null;
                });
            }

            @Override
            public List<WaitingExternalTask> waitingExternalTasks(String externalSystem, String afterTaskId, int limit) {
                return observeUnchecked(WORKFLOW_STORE_FIND, ignored -> SUCCESS,
                        () -> delegate.waitingExternalTasks(externalSystem, afterTaskId, limit));
            }

            @Override
            public Optional<WaitingExternalTask> findExternalTask(String taskId) {
                return observeUnchecked(WORKFLOW_STORE_FIND, ignored -> SUCCESS,
                        () -> delegate.findExternalTask(taskId));
            }

            @Override
            public Optional<String> findTaskCheckpoint(String taskId) {
                return observeUnchecked(WORKFLOW_STORE_FIND, ignored -> SUCCESS,
                        () -> delegate.findTaskCheckpoint(taskId));
            }

            @Override
            public WorkflowOpenWork openWork() {
                return observeUnchecked(WORKFLOW_STORE_FIND, ignored -> SUCCESS, delegate::openWork);
            }
        };
    }

    /// Returns an OpenTelemetry-backed workflow observation hook with W3C traceparent propagation.
    public WorkflowObservation workflowObservation() {
        return new WorkflowObservation() {
            @Override
            public Optional<String> currentTraceParent() {
                Map<String, String> carrier = new HashMap<>(4);
                W3CTraceContextPropagator.getInstance().inject(Context.current(), carrier, Map::put);
                String traceParent = carrier.get(TRACEPARENT_HEADER);
                if (traceParent != null && !traceParent.isBlank()) {
                    return Optional.of(traceParent.strip());
                }
                return Optional.empty();
            }

            @Override
            public <T> T observeOperation(String operation, String workflowCode, Supplier<T> action) {
                Span span = tracer.spanBuilder(operation)
                        .setAttribute(OPERATION_ATTRIBUTE, operation)
                        .setAttribute(WORKFLOW_CODE_ATTRIBUTE, workflowCode)
                        .startSpan();
                try (Scope ignored = span.makeCurrent()) {
                    T result = action.get();
                    record(operation, SUCCESS);
                    return result;
                } catch (RuntimeException exception) {
                    span.setStatus(StatusCode.ERROR);
                    record(operation, ERROR);
                    throw exception;
                } finally {
                    span.end();
                }
            }

            @Override
            public <T> T observeTask(String workflowCode, String taskKey, String handlerCode,
                                     String parentTraceParent, Supplier<T> action) {
                Context parentContext = Context.root();
                if (parentTraceParent != null && !parentTraceParent.isBlank()) {
                    parentContext = W3CTraceContextPropagator.getInstance()
                            .extract(Context.root(), Map.of(TRACEPARENT_HEADER, parentTraceParent), MAP_GETTER);
                }
                Span span = tracer.spanBuilder(WORKFLOW_TASK_EXECUTE)
                        .setParent(parentContext)
                        .setAttribute(OPERATION_ATTRIBUTE, WORKFLOW_TASK_EXECUTE)
                        .setAttribute(WORKFLOW_CODE_ATTRIBUTE, workflowCode)
                        .setAttribute(WORKFLOW_HANDLER_ATTRIBUTE, handlerCode)
                        .startSpan();
                try (Scope ignored = span.makeCurrent()) {
                    T result = action.get();
                    record(WORKFLOW_TASK_EXECUTE, SUCCESS);
                    return result;
                } catch (RuntimeException exception) {
                    span.setStatus(StatusCode.ERROR);
                    record(WORKFLOW_TASK_EXECUTE, ERROR);
                    throw exception;
                } finally {
                    span.end();
                }
            }
        };
    }

    private <T> T observeUnchecked(String operation, Function<T, String> outcome, CheckedSupplier<T> action) {
        try {
            return observeChecked(operation, outcome, action);
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Observation delegate failed", exception);
        }
    }

    private <T> T observeChecked(String operation, Function<T, String> outcome, CheckedSupplier<T> action)
            throws Exception {
        Span span = tracer.spanBuilder(operation).startSpan();
        try (Scope ignored = span.makeCurrent()) {
            T result = action.get();
            record(operation, outcome.apply(result));
            return result;
        } catch (Exception exception) {
            span.setStatus(StatusCode.ERROR);
            record(operation, ERROR);
            throw exception;
        } finally {
            span.end();
        }
    }

    private void record(String operation, String outcome) {
        Attributes attributes = Attributes.builder()
                .put(OPERATION_ATTRIBUTE, operation)
                .put(OUTCOME_ATTRIBUTE, outcome)
                .build();
        Span.current().setAllAttributes(attributes);
        operationCounter.add(1, attributes);
    }

    @FunctionalInterface
    private interface CheckedSupplier<T> {

        T get() throws Exception;
    }
}
