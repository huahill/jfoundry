package io.huahill.jfoundry.application.workflow;

import org.jmolecules.event.types.DomainEvent;
import java.time.Instant;

/// Same fact for local event dispatch and workflow history.
public record WorkflowEvent(String workflowId, long number, Kind kind, Instant occurredAt,
                            int round) implements DomainEvent {
    public enum Kind { CREATED, STARTED, CANCEL_REQUESTED, RESUMED, SUCCEEDED, FAILED, CANCELLED }
}
