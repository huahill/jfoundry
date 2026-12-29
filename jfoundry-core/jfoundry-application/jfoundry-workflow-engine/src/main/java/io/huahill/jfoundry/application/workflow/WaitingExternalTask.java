package io.huahill.jfoundry.application.workflow;

import java.time.Instant;
import java.util.Objects;

/// Read-only projection of an external asynchronous task wait owned by the workflow store.
public record WaitingExternalTask(String taskId, String workflowId, String taskKey,
                                  String externalSystem, String externalReference,
                                  String attemptId, Instant timeoutAt) {
    public WaitingExternalTask {
        Objects.requireNonNull(taskId, "taskId must not be null");
        Objects.requireNonNull(workflowId, "workflowId must not be null");
        Objects.requireNonNull(taskKey, "taskKey must not be null");
        Objects.requireNonNull(externalSystem, "externalSystem must not be null");
        Objects.requireNonNull(externalReference, "externalReference must not be null");
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        Objects.requireNonNull(timeoutAt, "timeoutAt must not be null");
    }
}
