package io.huahill.jfoundry.infrastructure.observability.spring;

import io.huahill.jfoundry.application.workflow.WorkflowObservation;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/// Micrometer Observation + Micrometer Tracing implementation of {@link WorkflowObservation}.
///
/// Captures W3C {@code traceparent} on submission and restores it when asynchronous workflow
/// workers execute task handlers so SQL and outbound HTTP spans join the submitting trace.
public final class MicrometerTracingWorkflowObservation implements WorkflowObservation {

    private static final String TRACEPARENT_HEADER = "traceparent";
    private static final String OPERATION_TAG = "jfoundry.operation";
    private static final String OUTCOME_TAG = "jfoundry.outcome";
    private static final String WORKFLOW_CODE_TAG = "jfoundry.workflow.code";
    private static final String WORKFLOW_HANDLER_TAG = "jfoundry.workflow.handler";

    private final ObservationRegistry observationRegistry;
    private final Tracer tracer;
    private final Propagator propagator;

    public MicrometerTracingWorkflowObservation(ObservationRegistry observationRegistry,
                                                Tracer tracer,
                                                Propagator propagator) {
        this.observationRegistry = Objects.requireNonNull(observationRegistry, "observationRegistry must not be null");
        this.tracer = Objects.requireNonNull(tracer, "tracer must not be null");
        this.propagator = Objects.requireNonNull(propagator, "propagator must not be null");
    }

    @Override
    public Optional<String> currentTraceParent() {
        var context = tracer.currentTraceContext().context();
        if (context == null) {
            return Optional.empty();
        }
        Map<String, String> carrier = new HashMap<>(4);
        propagator.inject(context, carrier, Map::put);
        String traceParent = carrier.get(TRACEPARENT_HEADER);
        if (traceParent != null && !traceParent.isBlank()) {
            return Optional.of(traceParent.strip());
        }
        return Optional.empty();
    }

    @Override
    public <T> T observeOperation(String operation, String workflowCode, Supplier<T> action) {
        Observation observation = Observation.createNotStarted(operation, observationRegistry)
                .lowCardinalityKeyValue(OPERATION_TAG, operation)
                .lowCardinalityKeyValue(WORKFLOW_CODE_TAG, workflowCode)
                .start();
        try (Observation.Scope ignored = observation.openScope()) {
            T result = action.get();
            observation.lowCardinalityKeyValue(OUTCOME_TAG, MicrometerJFoundryObservability.SUCCESS);
            return result;
        } catch (Throwable exception) {
            observation.lowCardinalityKeyValue(OUTCOME_TAG, MicrometerJFoundryObservability.ERROR);
            throw exception;
        } finally {
            observation.stop();
        }
    }

    @Override
    public <T> T observeTask(String workflowCode, String taskKey, String handlerCode,
                             String parentTraceParent, Supplier<T> action) {
        if (parentTraceParent == null || parentTraceParent.isBlank()) {
            return runObservedTask(workflowCode, handlerCode, action);
        }
        Map<String, String> carrier = Map.of(TRACEPARENT_HEADER, parentTraceParent);
        Span span = propagator.extract(carrier, Map::get)
                .name(MicrometerJFoundryObservability.WORKFLOW_TASK_EXECUTE)
                .tag(OPERATION_TAG, MicrometerJFoundryObservability.WORKFLOW_TASK_EXECUTE)
                .tag(WORKFLOW_CODE_TAG, workflowCode)
                .tag(WORKFLOW_HANDLER_TAG, handlerCode)
                .start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(span)) {
            T result = action.get();
            span.tag(OUTCOME_TAG, MicrometerJFoundryObservability.SUCCESS);
            return result;
        } catch (Throwable exception) {
            span.tag(OUTCOME_TAG, MicrometerJFoundryObservability.ERROR);
            throw exception;
        } finally {
            span.end();
        }
    }

    private <T> T runObservedTask(String workflowCode, String handlerCode, Supplier<T> action) {
        Observation observation = Observation.createNotStarted(
                        MicrometerJFoundryObservability.WORKFLOW_TASK_EXECUTE, observationRegistry)
                .lowCardinalityKeyValue(OPERATION_TAG, MicrometerJFoundryObservability.WORKFLOW_TASK_EXECUTE)
                .lowCardinalityKeyValue(WORKFLOW_CODE_TAG, workflowCode)
                .lowCardinalityKeyValue(WORKFLOW_HANDLER_TAG, handlerCode)
                .start();
        try (Observation.Scope ignored = observation.openScope()) {
            T result = action.get();
            observation.lowCardinalityKeyValue(OUTCOME_TAG, MicrometerJFoundryObservability.SUCCESS);
            return result;
        } catch (Throwable exception) {
            observation.lowCardinalityKeyValue(OUTCOME_TAG, MicrometerJFoundryObservability.ERROR);
            throw exception;
        } finally {
            observation.stop();
        }
    }
}
