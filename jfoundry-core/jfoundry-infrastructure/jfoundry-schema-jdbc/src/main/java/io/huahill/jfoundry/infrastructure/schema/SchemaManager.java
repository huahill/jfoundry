package io.huahill.jfoundry.infrastructure.schema;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.jspecify.annotations.Nullable;

import javax.sql.DataSource;
import java.util.Objects;

/// Primary runtime-neutral entry point for read-only inspection, preview planning, optional
/// authorized migration, and final verification.
public final class SchemaManager {

    private final JdbcSchemaInspector inspector;

    public SchemaManager() {
        this(new JdbcSchemaInspector());
    }

    public SchemaManager(JdbcSchemaInspector inspector) {
        this.inspector = Objects.requireNonNull(inspector, "inspector must not be null");
    }

    /// Runs a purely read-only inspection, plans pending actions, and computes the verification result.
    public SchemaCheckOutcome inspectAndVerify(DataSource dataSource,
                                               SchemaTarget target,
                                               SchemaDefinition definition,
                                               SchemaPolicy policy) {
        SchemaReport report = inspector.inspect(dataSource, target, definition);
        MigrationPlan plan = SchemaPlanner.plan(definition, report, policy);
        SchemaVerificationResult verification = SchemaPlanner.verify(report, policy);
        return new SchemaCheckOutcome(report, plan, verification, null);
    }

    /// Runs a purely read-only inspection via {@link JdbcConnectionAccess}.
    public SchemaCheckOutcome inspectAndVerify(JdbcConnectionAccess access,
                                               SchemaTarget target,
                                               SchemaDefinition definition,
                                               SchemaPolicy policy) {
        SchemaReport report = inspector.inspect(access, target, definition);
        MigrationPlan plan = SchemaPlanner.plan(definition, report, policy);
        SchemaVerificationResult verification = SchemaPlanner.verify(report, policy);
        return new SchemaCheckOutcome(report, plan, verification, null);
    }

    /// Inspects, optionally delegates authorized steps to {@code migrator}, and always runs final
    /// verification against the resulting observed schema state.
    ///
    /// If automatic migration is explicitly enabled by policy for this capability and executable steps
    /// exist, a non-null {@link SchemaMigrator} is required; otherwise an {@link IllegalStateException}
    /// is thrown with a clear configuration message.
    public SchemaCheckOutcome run(DataSource dataSource,
                                  SchemaTarget target,
                                  SchemaDefinition definition,
                                  SchemaPolicy policy,
                                  @Nullable SchemaMigrator migrator) {
        Objects.requireNonNull(dataSource, "dataSource must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(policy, "policy must not be null");

        var effective = policy.forCapability(definition.capability());
        if (effective.mode() != MigrationMode.MANUAL && migrator == null) {
            throw new IllegalStateException(
                    "Schema migration mode " + effective.mode() + " is configured for capability '"
                            + definition.capability()
                            + "', but no SchemaMigrator is available. Add io.github.huahill:jfoundry-schema-migrator-jdbc "
                            + "or switch jfoundry.schema.migration.mode to MANUAL.");
        }

        SchemaReport initialReport = inspector.inspect(dataSource, target, definition);
        MigrationPlan initialPlan = SchemaPlanner.plan(definition, initialReport, policy);

        if (effective.mode() == MigrationMode.MANUAL || !initialPlan.hasExecutableSteps()) {
            SchemaVerificationResult verification = SchemaPlanner.verify(initialReport, policy);
            return new SchemaCheckOutcome(initialReport, initialPlan, verification, null);
        }

        SchemaMigrator.MigrationOutcome migrationOutcome = migrator.migrate(target, definition, policy);
        SchemaReport finalReport = migrationOutcome.finalReport();
        MigrationPlan finalPlan = SchemaPlanner.plan(definition, finalReport, policy);
        SchemaVerificationResult verification = SchemaPlanner.verify(finalReport, policy);
        return new SchemaCheckOutcome(finalReport, finalPlan, verification, migrationOutcome);
    }

    /// Runs {@link #run} and throws {@link SchemaValidationException} if final verification fails.
    public SchemaCheckOutcome enforce(DataSource dataSource,
                                      SchemaTarget target,
                                      SchemaDefinition definition,
                                      SchemaPolicy policy,
                                      @Nullable SchemaMigrator migrator) {
        SchemaCheckOutcome outcome = run(dataSource, target, definition, policy, migrator);
        if (!outcome.verification().allowStartup()) {
            throw new SchemaValidationException(outcome.report(), outcome.plan(), outcome.verification());
        }
        return outcome;
    }

    /// Combined output of schema inspection, planning, optional migration, and final verification.
    public record SchemaCheckOutcome(
            SchemaReport report,
            MigrationPlan plan,
            SchemaVerificationResult verification,
            SchemaMigrator.@Nullable MigrationOutcome migrationOutcome
    ) {
        public SchemaCheckOutcome {
            Objects.requireNonNull(report, "report must not be null");
            Objects.requireNonNull(plan, "plan must not be null");
            Objects.requireNonNull(verification, "verification must not be null");
        }
    }
}
