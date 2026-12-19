package io.huahill.jfoundry.application.workflow;

import org.jmolecules.event.types.DomainEvent;

import java.time.Instant;

/// A nonhistorical notification for intermediate task changes. Renewals and checkpoints are silent.
public record WorkflowProgress(String workflowId, Instant occurredAt) implements DomainEvent {}
