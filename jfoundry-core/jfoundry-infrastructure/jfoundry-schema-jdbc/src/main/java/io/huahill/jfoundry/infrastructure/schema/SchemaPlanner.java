package io.huahill.jfoundry.infrastructure.schema;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/// Pure, side-effect-free planner and final verifier for framework database schemas.
///
/// Separates two independent questions:
/// 1. {@link #plan(SchemaDefinition, SchemaReport, SchemaPolicy)} computes ordered migration steps
///    based on observed database state and consumer-granted DDL authority.
/// 2. {@link #verify(SchemaReport, SchemaPolicy)} judges whether the final observed database state
///    satisfies the framework's runtime requirements; no migration mode can bypass required checks.
public final class SchemaPlanner {

    private SchemaPlanner() {
    }

    /// Computes an ordered, previewable {@link MigrationPlan} without mutating the database.
    public static MigrationPlan plan(SchemaDefinition definition, SchemaReport report, SchemaPolicy policy) {
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(policy, "policy must not be null");
        if (!definition.capability().equals(report.capability())) {
            throw new IllegalArgumentException(
                    "Capability mismatch between definition (" + definition.capability()
                            + ") and report (" + report.capability() + ")");
        }

        var effective = policy.forCapability(definition.capability());
        var findingsById = new HashMap<String, RequirementFinding>();
        for (var finding : report.findings()) {
            findingsById.put(finding.requirement().id(), finding);
        }

        boolean inspectionBlocked = !report.errors().isEmpty() || report.mutationAttemptedWithUnknownOutcome();
        var planned = new ArrayList<PlannedStep>();
        var stepDisposition = new HashMap<String, PlannedStepDisposition>();

        for (MigrationStep step : definition.orderedSteps()) {
            PlannedStep decision = evaluateStep(
                    step, report, effective, findingsById, stepDisposition, inspectionBlocked);
            planned.add(decision);
            stepDisposition.put(step.id(), decision.disposition());
        }

        return new MigrationPlan(report.target(), definition.capability(), planned);
    }

    /// Evaluates startup readiness purely from final observed evidence and verification strictness.
    public static SchemaVerificationResult verify(SchemaReport report, SchemaPolicy policy) {
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(policy, "policy must not be null");

        var effective = policy.forCapability(report.capability());
        var blockingFindings = new ArrayList<RequirementFinding>();
        var warningFindings = new ArrayList<RequirementFinding>();
        var infoFindings = new ArrayList<RequirementFinding>();
        var blockingErrors = new ArrayList<>(report.errors());

        if (report.mutationAttemptedWithUnknownOutcome() && blockingErrors.isEmpty()) {
            blockingErrors.add("Schema mutation ended with an unknown outcome; manual verification is required.");
        }
        if (report.inspectionStatus() == InspectionStatus.INCOMPLETE
                && report.findings().isEmpty()
                && blockingErrors.isEmpty()) {
            blockingErrors.add("Schema inspection was incomplete and could not verify required objects.");
        }

        for (RequirementFinding finding : report.findings()) {
            if (finding.status() == RequirementStatus.SATISFIED) {
                continue;
            }
            switch (finding.requirement().necessity()) {
                case REQUIRED -> blockingFindings.add(finding);
                case RECOMMENDED -> {
                    if (effective.failOnRecommended()) {
                        blockingFindings.add(finding);
                    } else {
                        warningFindings.add(finding);
                    }
                }
                case OPTIONAL -> infoFindings.add(finding);
            }
        }

        SchemaVerificationResult.Verdict verdict;
        if (!blockingFindings.isEmpty() || !blockingErrors.isEmpty()) {
            verdict = SchemaVerificationResult.Verdict.FAIL;
        } else if (!warningFindings.isEmpty()) {
            verdict = SchemaVerificationResult.Verdict.WARN;
        } else {
            verdict = SchemaVerificationResult.Verdict.PASS;
        }

        return new SchemaVerificationResult(
                report.target(),
                report.capability(),
                verdict,
                blockingFindings,
                warningFindings,
                infoFindings,
                blockingErrors);
    }

    private static PlannedStep evaluateStep(MigrationStep step,
                                            SchemaReport report,
                                            SchemaPolicy.EffectivePolicy effective,
                                            Map<String, RequirementFinding> findingsById,
                                            Map<String, PlannedStepDisposition> priorDispositions,
                                            boolean inspectionBlocked) {
        if (inspectionBlocked) {
            return new PlannedStep(step, PlannedStepDisposition.BLOCKED_UNKNOWN,
                    "Inspection reported errors or unknown post-mutation state; automatic DDL is blocked.", null);
        }

        boolean allSatisfied = true;
        boolean hasConflict = false;
        boolean hasUnknown = false;
        var conflictReasons = new ArrayList<String>();
        var unknownReasons = new ArrayList<String>();

        for (String reqId : step.satisfiesRequirementIds()) {
            RequirementFinding finding = findingsById.get(reqId);
            if (finding == null) {
                hasUnknown = true;
                allSatisfied = false;
                unknownReasons.add("Missing inspection evidence for requirement " + reqId);
                continue;
            }
            switch (finding.status()) {
                case SATISFIED -> {
                }
                case MISSING -> allSatisfied = false;
                case CONFLICT -> {
                    hasConflict = true;
                    allSatisfied = false;
                    conflictReasons.add(reqId + ": " + finding.detail());
                }
                case UNKNOWN -> {
                    hasUnknown = true;
                    allSatisfied = false;
                    unknownReasons.add(reqId + ": " + finding.detail());
                }
            }
        }

        if (allSatisfied) {
            return new PlannedStep(step, PlannedStepDisposition.SKIP_ALREADY_SATISFIED,
                    "All postcondition requirements are already satisfied.", null);
        }
        if (hasConflict) {
            return new PlannedStep(step, PlannedStepDisposition.BLOCKED_CONFLICT,
                    "Conflicting physical object detected: " + String.join("; ", conflictReasons), null);
        }
        if (hasUnknown) {
            return new PlannedStep(step, PlannedStepDisposition.BLOCKED_UNKNOWN,
                    "Cannot prove requirement state safely: " + String.join("; ", unknownReasons), null);
        }

        // Check prerequisite step dispositions before checking authorization/execution.
        for (String depId : step.dependsOn()) {
            PlannedStepDisposition depState = priorDispositions.get(depId);
            if (depState != PlannedStepDisposition.SKIP_ALREADY_SATISFIED
                    && depState != PlannedStepDisposition.EXECUTE) {
                return new PlannedStep(step, PlannedStepDisposition.BLOCKED_PRECONDITION,
                        "Prerequisite step '" + depId + "' is not satisfied or executable (" + depState + ").", null);
            }
        }

        // Check policy authorization.
        if (!effective.mode().permits(step.authorization())) {
            return new PlannedStep(step, PlannedStepDisposition.DEFER_UNAUTHORIZED,
                    "Step requires " + step.authorization() + " authorization, not permitted under mode "
                            + effective.mode() + ".",
                    null);
        }

        // Check dialect & safe online DDL version support (never silently downgrade to blocking DDL).
        var scriptOpt = step.scriptFor(report.dialectId());
        if (scriptOpt.isEmpty()) {
            return new PlannedStep(step, PlannedStepDisposition.BLOCKED_PRECONDITION,
                    "No vetted script for dialect '" + report.dialectId()
                            + "'; execute manually without silent fallback.",
                    null);
        }
        DialectScript script = scriptOpt.get();
        if (!script.supportsDatabaseMajorVersion(report.databaseMajorVersion())) {
            return new PlannedStep(step, PlannedStepDisposition.BLOCKED_PRECONDITION,
                    "Database " + report.dialectId() + " major version " + report.databaseMajorVersion()
                            + " does not meet minimum safe DDL version " + script.minimumMajorVersion()
                            + "; manual execution required.",
                    null);
        }

        return new PlannedStep(step, PlannedStepDisposition.EXECUTE,
                "Authorized (" + effective.mode() + " permits " + step.authorization()
                        + ") with verified dialect script " + script.resourcePath() + ".",
                script);
    }
}
