package io.huahill.jfoundry.infrastructure.schema;

import java.util.List;
import java.util.Objects;

/// Ordered, read-only execution plan produced from a {@link SchemaReport} and {@link SchemaPolicy}.
public record MigrationPlan(
        SchemaTarget target,
        String capability,
        List<PlannedStep> steps
) {

    public MigrationPlan {
        Objects.requireNonNull(target, "target must not be null");
        if (capability == null || capability.isBlank()) {
            throw new IllegalArgumentException("capability must not be blank");
        }
        steps = List.copyOf(Objects.requireNonNull(steps, "steps must not be null"));
    }

    public List<PlannedStep> executableSteps() {
        return steps.stream().filter(s -> s.disposition() == PlannedStepDisposition.EXECUTE).toList();
    }

    public List<PlannedStep> deferredSteps() {
        return steps.stream().filter(s -> s.disposition() == PlannedStepDisposition.DEFER_UNAUTHORIZED).toList();
    }

    public List<PlannedStep> blockedSteps() {
        return steps.stream()
                .filter(s -> s.disposition() == PlannedStepDisposition.BLOCKED_CONFLICT
                        || s.disposition() == PlannedStepDisposition.BLOCKED_UNKNOWN
                        || s.disposition() == PlannedStepDisposition.BLOCKED_PRECONDITION)
                .toList();
    }

    public boolean hasExecutableSteps() {
        return !executableSteps().isEmpty();
    }
}
