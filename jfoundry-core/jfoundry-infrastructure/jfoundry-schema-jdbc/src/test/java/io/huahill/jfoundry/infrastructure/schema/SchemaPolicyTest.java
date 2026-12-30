package io.huahill.jfoundry.infrastructure.schema;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SchemaPolicyTest {

    private static final String VALID_SHA256 = "0".repeat(64);
    private static final DialectScript PG_SCRIPT = new DialectScript(
            "postgresql", "jfoundry/sql/workflow/postgresql/migrations/V002__add_workflow_task_indexes.sql",
            VALID_SHA256, 14, true, false);

    static Stream<Arguments> all54Combinations() {
        var combinations = new ArrayList<Arguments>(54);
        for (RequirementNecessity necessity : RequirementNecessity.values()) {
            for (MigrationAuthorization auth : MigrationAuthorization.values()) {
                for (MigrationMode mode : MigrationMode.values()) {
                    for (boolean failOnRecommended : new boolean[]{false, true}) {
                        combinations.add(Arguments.of(necessity, auth, mode, failOnRecommended));
                    }
                }
            }
        }
        assertThat(combinations).hasSize(54);
        return combinations.stream();
    }

    @ParameterizedTest(name = "{0} / {1} / {2} / strict={3}")
    @MethodSource("all54Combinations")
    void evaluatesAll54PolicyCombinationsForMissingRequirement(RequirementNecessity necessity,
                                                             MigrationAuthorization authorization,
                                                             MigrationMode mode,
                                                             boolean failOnRecommended) {
        var req = requirement("req-1", necessity, "step-1");
        var step = step("step-1", necessity, authorization, List.of(), List.of("req-1"), Map.of("postgresql", PG_SCRIPT));
        var definition = new SchemaDefinition(SchemaCapabilities.WORKFLOW, "V002", List.of(req), List.of(step), Map.of());
        var policy = SchemaPolicy.of(mode, failOnRecommended);

        var report = new SchemaReport(
                SchemaTarget.defaultTarget(),
                SchemaCapabilities.WORKFLOW,
                "postgresql",
                "16.4",
                16,
                InspectionStatus.INSPECTED,
                List.of(RequirementFinding.missing(req, "index missing", PG_SCRIPT.resourcePath(), "run migration")),
                List.of(),
                false);

        MigrationPlan plan = SchemaPlanner.plan(definition, report, policy);
        assertThat(plan.steps()).hasSize(1);

        boolean expectedExecutable = mode.permits(authorization);
        assertThat(plan.steps().getFirst().disposition()).isEqualTo(
                expectedExecutable ? PlannedStepDisposition.EXECUTE : PlannedStepDisposition.DEFER_UNAUTHORIZED);

        // Final verification judges strictly from final observed evidence, never bypassed by mode.
        SchemaVerificationResult verification = SchemaPlanner.verify(report, policy);
        switch (necessity) {
            case REQUIRED -> {
                assertThat(verification.verdict()).isEqualTo(SchemaVerificationResult.Verdict.FAIL);
                assertThat(verification.allowStartup()).isFalse();
                assertThat(verification.blockingFindings()).hasSize(1);
            }
            case RECOMMENDED -> {
                if (failOnRecommended) {
                    assertThat(verification.verdict()).isEqualTo(SchemaVerificationResult.Verdict.FAIL);
                    assertThat(verification.allowStartup()).isFalse();
                    assertThat(verification.blockingFindings()).hasSize(1);
                } else {
                    assertThat(verification.verdict()).isEqualTo(SchemaVerificationResult.Verdict.WARN);
                    assertThat(verification.allowStartup()).isTrue();
                    assertThat(verification.warningFindings()).hasSize(1);
                }
            }
            case OPTIONAL -> {
                assertThat(verification.verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
                assertThat(verification.allowStartup()).isTrue();
                assertThat(verification.infoFindings()).hasSize(1);
            }
        }
    }

    @Test
    void unknownAndConflictStatesNeverPlanExecutionAndBlockRequiredStartup() {
        for (RequirementStatus status : List.of(RequirementStatus.UNKNOWN, RequirementStatus.CONFLICT)) {
            for (RequirementNecessity necessity : RequirementNecessity.values()) {
                var req = requirement("req-1", necessity, "step-1");
                var step = step("step-1", necessity, MigrationAuthorization.SAFE,
                        List.of(), List.of("req-1"), Map.of("postgresql", PG_SCRIPT));
                var definition = new SchemaDefinition(SchemaCapabilities.WORKFLOW, "V002", List.of(req), List.of(step), Map.of());
                var finding = status == RequirementStatus.UNKNOWN
                        ? RequirementFinding.unknown(req, "insufficient metadata privileges", "grant SELECT on pg_catalog")
                        : RequirementFinding.conflict(req, "jfoundry_workflow_task_status_lease", "invalid index", "drop and recreate");
                var report = new SchemaReport(
                        SchemaTarget.defaultTarget(),
                        SchemaCapabilities.WORKFLOW,
                        "postgresql",
                        "16.4",
                        16,
                        status == RequirementStatus.UNKNOWN ? InspectionStatus.INCOMPLETE : InspectionStatus.INSPECTED,
                        List.of(finding),
                        List.of(),
                        false);

                MigrationPlan plan = SchemaPlanner.plan(definition, report, SchemaPolicy.of(MigrationMode.AUTO, false));
                assertThat(plan.executableSteps()).isEmpty();
                assertThat(plan.steps().getFirst().disposition()).isEqualTo(
                        status == RequirementStatus.UNKNOWN
                                ? PlannedStepDisposition.BLOCKED_UNKNOWN
                                : PlannedStepDisposition.BLOCKED_CONFLICT);

                SchemaVerificationResult nonStrict = SchemaPlanner.verify(report, SchemaPolicy.of(MigrationMode.AUTO, false));
                SchemaVerificationResult strict = SchemaPlanner.verify(report, SchemaPolicy.of(MigrationMode.AUTO, true));
                if (necessity == RequirementNecessity.REQUIRED) {
                    assertThat(nonStrict.allowStartup()).isFalse();
                    assertThat(strict.allowStartup()).isFalse();
                } else if (necessity == RequirementNecessity.RECOMMENDED) {
                    assertThat(nonStrict.verdict()).isEqualTo(SchemaVerificationResult.Verdict.WARN);
                    assertThat(strict.allowStartup()).isFalse();
                }
            }
        }
    }

    @Test
    void blocksDependentStepsWhenPrerequisiteIsUnauthorizedOrBlocked() {
        var req1 = requirement("req-1", RequirementNecessity.REQUIRED, "step-1");
        var req2 = requirement("req-2", RequirementNecessity.RECOMMENDED, "step-2");
        var step1 = step("step-1", RequirementNecessity.REQUIRED, MigrationAuthorization.EXPLICIT,
                List.of(), List.of("req-1"), Map.of("postgresql", PG_SCRIPT));
        var step2 = step("step-2", RequirementNecessity.RECOMMENDED, MigrationAuthorization.SAFE,
                List.of("step-1"), List.of("req-2"), Map.of("postgresql", PG_SCRIPT));
        var definition = new SchemaDefinition(SchemaCapabilities.WORKFLOW, "V002",
                List.of(req1, req2), List.of(step2, step1), Map.of());

        var report = new SchemaReport(
                SchemaTarget.defaultTarget(),
                SchemaCapabilities.WORKFLOW,
                "postgresql",
                "16.4",
                16,
                InspectionStatus.INSPECTED,
                List.of(
                        RequirementFinding.missing(req1, "missing 1", PG_SCRIPT.resourcePath(), "apply step 1"),
                        RequirementFinding.missing(req2, "missing 2", PG_SCRIPT.resourcePath(), "apply step 2")),
                List.of(),
                false);

        MigrationPlan plan = SchemaPlanner.plan(definition, report, SchemaPolicy.of(MigrationMode.AUTO_SAFE, false));
        assertThat(plan.steps()).extracting(p -> p.step().id()).containsExactly("step-1", "step-2");
        assertThat(plan.steps().get(0).disposition()).isEqualTo(PlannedStepDisposition.DEFER_UNAUTHORIZED);
        assertThat(plan.steps().get(1).disposition()).isEqualTo(PlannedStepDisposition.BLOCKED_PRECONDITION);
    }

    @Test
    void blocksExecutionWithoutSilentFallbackWhenDatabaseVersionOrDialectIsUnsupported() {
        var req = requirement("req-1", RequirementNecessity.RECOMMENDED, "step-1");
        var step = step("step-1", RequirementNecessity.RECOMMENDED, MigrationAuthorization.EXPLICIT,
                List.of(), List.of("req-1"), Map.of("postgresql", PG_SCRIPT));
        var definition = new SchemaDefinition(SchemaCapabilities.WORKFLOW, "V002", List.of(req), List.of(step), Map.of());

        // PostgreSQL 13 is below minimum major version 14.
        var oldPgReport = new SchemaReport(
                SchemaTarget.defaultTarget(), SchemaCapabilities.WORKFLOW, "postgresql", "13.15", 13,
                InspectionStatus.INSPECTED,
                List.of(RequirementFinding.missing(req, "missing", PG_SCRIPT.resourcePath(), "manual")),
                List.of(), false);
        assertThat(SchemaPlanner.plan(definition, oldPgReport, SchemaPolicy.of(MigrationMode.AUTO, false))
                .steps().getFirst().disposition()).isEqualTo(PlannedStepDisposition.BLOCKED_PRECONDITION);

        // H2 has no vetted online DDL script.
        var h2Report = new SchemaReport(
                SchemaTarget.defaultTarget(), SchemaCapabilities.WORKFLOW, "h2", "2.5.252", 2,
                InspectionStatus.INSPECTED,
                List.of(RequirementFinding.missing(req, "missing", null, "manual")),
                List.of(), false);
        assertThat(SchemaPlanner.plan(definition, h2Report, SchemaPolicy.of(MigrationMode.AUTO, false))
                .steps().getFirst().disposition()).isEqualTo(PlannedStepDisposition.BLOCKED_PRECONDITION);
    }

    @Test
    void inspectionErrorsAndUnknownPostMutationStateAlwaysFailVerificationAndBlockDdl() {
        var req = requirement("req-1", RequirementNecessity.OPTIONAL, "step-1");
        var step = step("step-1", RequirementNecessity.OPTIONAL, MigrationAuthorization.SAFE,
                List.of(), List.of("req-1"), Map.of("postgresql", PG_SCRIPT));
        var definition = new SchemaDefinition(SchemaCapabilities.WORKFLOW, "V002", List.of(req), List.of(step), Map.of());

        var errorReport = new SchemaReport(
                SchemaTarget.defaultTarget(), SchemaCapabilities.WORKFLOW, "postgresql", "16.4", 16,
                InspectionStatus.INCOMPLETE,
                List.of(RequirementFinding.satisfied(req, "idx", "ok")),
                List.of("Connection refused"),
                false);
        assertThat(SchemaPlanner.plan(definition, errorReport, SchemaPolicy.of(MigrationMode.AUTO, false))
                .executableSteps()).isEmpty();
        assertThat(SchemaPlanner.verify(errorReport, SchemaPolicy.defaults()).allowStartup()).isFalse();

        var postWriteUnknown = new SchemaReport(
                SchemaTarget.defaultTarget(), SchemaCapabilities.WORKFLOW, "postgresql", "16.4", 16,
                InspectionStatus.INSPECTED,
                List.of(RequirementFinding.satisfied(req, "idx", "ok")),
                List.of(),
                false).withMutationUnknownOutcome("Connection lost after DDL started");
        assertThat(SchemaPlanner.plan(definition, postWriteUnknown, SchemaPolicy.of(MigrationMode.AUTO, false))
                .executableSteps()).isEmpty();
        assertThat(SchemaPlanner.verify(postWriteUnknown, SchemaPolicy.defaults()).allowStartup()).isFalse();
    }

    @Test
    void perCapabilityOverridesCanOnlyTightenPolicyAndNeverWiden() {
        var tightened = new SchemaPolicy(
                MigrationMode.AUTO,
                false,
                Map.of(SchemaCapabilities.WORKFLOW, new SchemaPolicy.CapabilityOverride(MigrationMode.MANUAL, true)));
        assertThat(tightened.forCapability(SchemaCapabilities.WORKFLOW))
                .isEqualTo(new SchemaPolicy.EffectivePolicy(MigrationMode.MANUAL, true));
        assertThat(tightened.forCapability(SchemaCapabilities.OUTBOX))
                .isEqualTo(new SchemaPolicy.EffectivePolicy(MigrationMode.AUTO, false));

        assertThatIllegalArgumentException().isThrownBy(() -> new SchemaPolicy(
                MigrationMode.MANUAL,
                false,
                Map.of(SchemaCapabilities.WORKFLOW, new SchemaPolicy.CapabilityOverride(MigrationMode.AUTO_SAFE, null))));

        assertThatIllegalArgumentException().isThrownBy(() -> new SchemaPolicy(
                MigrationMode.AUTO_SAFE,
                false,
                Map.of(SchemaCapabilities.WORKFLOW, new SchemaPolicy.CapabilityOverride(MigrationMode.AUTO, null))));

        assertThatIllegalArgumentException().isThrownBy(() -> new SchemaPolicy(
                MigrationMode.AUTO,
                true,
                Map.of(SchemaCapabilities.WORKFLOW, new SchemaPolicy.CapabilityOverride(null, false))));
    }

    @Test
    void rejectsUnknownModesCyclicDependenciesDbMigrationPathsAndImplicitTenants() {
        assertThat(MigrationMode.parse("manual")).isEqualTo(MigrationMode.MANUAL);
        assertThat(MigrationMode.parse("auto-safe")).isEqualTo(MigrationMode.AUTO_SAFE);
        assertThat(MigrationMode.parse("AUTO")).isEqualTo(MigrationMode.AUTO);
        assertThatIllegalArgumentException().isThrownBy(() -> MigrationMode.parse("VALIDATE"));
        assertThatIllegalArgumentException().isThrownBy(() -> MigrationMode.parse("NONE"));

        assertThatIllegalArgumentException().isThrownBy(() -> new DialectScript(
                "postgresql", "db/migration/V1__bad.sql", VALID_SHA256, 14, false, true));

        assertThatIllegalArgumentException().isThrownBy(() ->
                new SchemaTarget("t1", "app", "public", "jfoundry_", "tenant-1", false));

        var alias1 = new SchemaTarget("primary-ds", null, "public", "jfoundry_", null, true);
        var alias2 = new SchemaTarget("replica-alias", null, "public", "jfoundry_", null, true);
        assertThat(alias1.canonicalLockScope("orders", "public"))
                .isEqualTo(alias2.canonicalLockScope("orders", "public"));

        var req1 = requirement("req-1", RequirementNecessity.REQUIRED, "s1");
        var req2 = requirement("req-2", RequirementNecessity.REQUIRED, "s2");
        var s1 = step("s1", RequirementNecessity.REQUIRED, MigrationAuthorization.SAFE,
                List.of("s2"), List.of("req-1"), Map.of());
        var s2 = step("s2", RequirementNecessity.REQUIRED, MigrationAuthorization.SAFE,
                List.of("s1"), List.of("req-2"), Map.of());
        assertThatIllegalArgumentException().isThrownBy(() ->
                new SchemaDefinition(SchemaCapabilities.WORKFLOW, "V001", List.of(req1, req2), List.of(s1, s2), Map.of()));
    }

    @Test
    void staysFreeOfSpringAndFlywayDependencies() {
        for (String forbidden : List.of(
                "org.springframework.context.ApplicationContext",
                "org.flywaydb.core.Flyway",
                "liquibase.Liquibase")) {
            assertThat(isClassPresent(forbidden))
                    .as("jfoundry-schema-jdbc must not depend on %s", forbidden)
                    .isFalse();
        }
    }

    private static boolean isClassPresent(String className) {
        try {
            Class.forName(className, false, SchemaPolicyTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }

    private static SchemaRequirement requirement(String id, RequirementNecessity necessity, String stepId) {
        return new SchemaRequirement(
                id,
                SchemaCapabilities.WORKFLOW,
                "V002",
                necessity,
                SchemaObjectSpec.IndexSpec.btree("workflow_task", "workflow_task_status_lease",
                        List.of("task_status", "lease_until")),
                "Workflow lease recovery index",
                "Worker polling scans the full task table without this index",
                stepId);
    }

    private static MigrationStep step(String id,
                                      RequirementNecessity necessity,
                                      MigrationAuthorization auth,
                                      List<String> dependsOn,
                                      List<String> satisfies,
                                      Map<String, DialectScript> scripts) {
        return new MigrationStep(
                id,
                SchemaCapabilities.WORKFLOW,
                "V002",
                "2.1.0",
                necessity,
                auth,
                dependsOn,
                satisfies,
                scripts,
                "Execute the V002 workflow index script.");
    }
}
