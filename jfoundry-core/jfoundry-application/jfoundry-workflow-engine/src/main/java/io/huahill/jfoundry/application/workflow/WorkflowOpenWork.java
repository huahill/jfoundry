package io.huahill.jfoundry.application.workflow;

/// Counts of non-terminal stages and tasks currently open in the workflow store.
public record WorkflowOpenWork(long openStages, long openTasks) {
    public WorkflowOpenWork {
        if (openStages < 0 || openTasks < 0) {
            throw new IllegalArgumentException("Open work counts must not be negative");
        }
    }
}
