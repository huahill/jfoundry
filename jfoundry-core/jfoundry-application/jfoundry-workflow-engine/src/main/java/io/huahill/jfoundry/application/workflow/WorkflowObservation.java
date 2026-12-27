package io.huahill.jfoundry.application.workflow;

import java.util.Optional;
import java.util.function.Supplier;

/// Optional observation and W3C trace-context propagation hook for workflow execution.
///
/// Implementations must record only bounded operational tags (such as workflow code,
/// handler code, and outcome) and avoid attaching business identifiers or payloads.
public interface WorkflowObservation {
    WorkflowObservation NOOP = new WorkflowObservation() {};

    /// Captures the active W3C traceparent from the calling thread during workflow submission.
    default Optional<String> currentTraceParent() {
        return Optional.empty();
    }

    /// Observes a workflow lifecycle operation such as submission.
    default <T> T observeOperation(String operation, String workflowCode, Supplier<T> action) {
        return action.get();
    }

    /// Observes asynchronous task handler execution with an optional persisted parent traceparent.
    default <T> T observeTask(String workflowCode, String taskKey, String handlerCode,
                              String parentTraceParent, Supplier<T> action) {
        return action.get();
    }
}
