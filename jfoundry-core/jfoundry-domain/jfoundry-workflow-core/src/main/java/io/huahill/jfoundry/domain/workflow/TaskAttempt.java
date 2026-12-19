package io.huahill.jfoundry.domain.workflow;

import java.time.Instant;
import java.util.Objects;

/// Execution history for one claim. Instant.MAX denotes an outstanding result.
public record TaskAttempt(String id, String worker, Instant started, Instant finished,
                          TaskStatus outcome, OutcomeCertainty certainty, String detail) {
    public TaskAttempt {
        WorkflowDefinition.requireKey(id);
        WorkflowDefinition.requireKey(worker);
        Objects.requireNonNull(started);
        Objects.requireNonNull(finished);
        Objects.requireNonNull(outcome);
        Objects.requireNonNull(certainty);
        Objects.requireNonNull(detail);
    }

    TaskAttempt finish(Instant now, TaskStatus result, OutcomeCertainty evidence, String reason) {
        if (!outcome.active()) throw new IllegalStateException("Attempt already settled");
        return new TaskAttempt(id, worker, started, result.active() ? Instant.MAX : now, result, evidence, reason);
    }
}
