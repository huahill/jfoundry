package io.huahill.jfoundry.domain.workflow;

import io.huahill.jfoundry.domain.specification.Specification;
import io.huahill.jfoundry.domain.statemachine.StateMachine;
import io.huahill.jfoundry.domain.statemachine.StateMachineBuilder;

import java.util.List;
import java.util.Objects;

import static io.huahill.jfoundry.domain.workflow.StageStatus.*;

/// Identity is scoped to the owning workflow. Only changed stages advance their version.
public record Stage(String id, StageStatus status, long version) {
    static final Specification<StageStatus> COMPLETE = state -> state == SUCCEEDED || state == SKIPPED;
    private static final StateMachine<StageStatus, StageStatus, Stage> TRANSITIONS =
            StateMachineBuilder.<StageStatus, StageStatus, Stage>builder()
                    .from(WAITING).on(RUNNING).to(RUNNING)
                    .from(WAITING).on(CANCELLED).to(CANCELLED)
                    .from(WAITING).on(SKIPPED).to(SKIPPED)
                    .from(RUNNING).on(SKIPPED).to(SKIPPED)
                    .from(RUNNING).on(SUCCEEDED).to(SUCCEEDED)
                    .from(RUNNING).on(FAILED).to(FAILED)
                    .from(RUNNING).on(CANCELLED).to(CANCELLED)
                    .from(FAILED).on(WAITING).to(WAITING)
                    .from(CANCELLED).on(WAITING).to(WAITING)
                    .build();

    public Stage {
        WorkflowDefinition.requireKey(id);
        Objects.requireNonNull(status);
        if (version < 0) throw new IllegalArgumentException("Negative stage version");
    }

    Stage advance(StageStatus target) {
        if (status == target) return this;
        if (status == WAITING && (target == FAILED || target == SUCCEEDED)) {
            return advance(RUNNING).advance(target);
        }
        return new Stage(id, TRANSITIONS.fire(status, target, this), version + 1);
    }

    static StageStatus summarize(List<StageStatus> children) {
        if (children.stream().allMatch(SKIPPED::equals)) return SKIPPED;
        if (children.stream().allMatch(COMPLETE::isSatisfiedBy)) return SUCCEEDED;
        if (children.stream().allMatch(WAITING::equals)) return WAITING;
        if (children.contains(RUNNING) || children.contains(WAITING)) return RUNNING;
        return children.contains(FAILED) ? FAILED : CANCELLED;
    }

    static StageStatus stateOf(TaskStatus state) {
        return switch (state) {
            case RUNNING, RETRY_WAIT, WAITING_ASYNC -> RUNNING;
            case WAITING -> WAITING;
            case SUCCEEDED -> SUCCEEDED;
            case FAILED, TIMED_OUT -> FAILED;
            case CANCELLED -> CANCELLED;
            case SKIPPED -> SKIPPED;
        };
    }
}
