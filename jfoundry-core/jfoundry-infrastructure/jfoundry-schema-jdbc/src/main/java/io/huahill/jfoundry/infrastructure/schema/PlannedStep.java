package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/// One step inside a {@link MigrationPlan}.
public record PlannedStep(
        MigrationStep step,
        PlannedStepDisposition disposition,
        String reason,
        @Nullable DialectScript selectedScript
) {

    public PlannedStep {
        Objects.requireNonNull(step, "step must not be null");
        Objects.requireNonNull(disposition, "disposition must not be null");
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
        if (disposition == PlannedStepDisposition.EXECUTE && selectedScript == null) {
            throw new IllegalArgumentException("EXECUTE planned step requires a selected DialectScript");
        }
    }
}
