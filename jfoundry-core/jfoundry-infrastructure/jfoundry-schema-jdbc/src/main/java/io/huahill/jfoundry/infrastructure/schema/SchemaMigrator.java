package io.huahill.jfoundry.infrastructure.schema;

import java.util.List;
import java.util.Objects;

/// Optional SPI implemented by a migration executor (such as {@code jfoundry-schema-migrator-jdbc})
/// to execute authorized {@link MigrationPlan} steps with database-level mutual exclusion.
public interface SchemaMigrator {

    /// Executes authorized steps for the target under a database-scoped lock, re-inspecting inside
    /// the lock and returning the final post-migration {@link SchemaReport} evidence.
    MigrationOutcome migrate(SchemaTarget target,
                             SchemaDefinition definition,
                             SchemaPolicy policy);

    /// Summary of an execution attempt returned by {@link SchemaMigrator}.
    record MigrationOutcome(
            SchemaTarget target,
            String capability,
            List<String> executedStepIds,
            List<String> skippedStepIds,
            List<String> failedStepIds,
            SchemaReport finalReport,
            boolean lockTimedOut
    ) {
        public MigrationOutcome {
            Objects.requireNonNull(target, "target must not be null");
            if (capability == null || capability.isBlank()) {
                throw new IllegalArgumentException("capability must not be blank");
            }
            executedStepIds = List.copyOf(Objects.requireNonNull(executedStepIds, "executedStepIds must not be null"));
            skippedStepIds = List.copyOf(Objects.requireNonNull(skippedStepIds, "skippedStepIds must not be null"));
            failedStepIds = List.copyOf(Objects.requireNonNull(failedStepIds, "failedStepIds must not be null"));
            Objects.requireNonNull(finalReport, "finalReport must not be null");
        }
    }
}
