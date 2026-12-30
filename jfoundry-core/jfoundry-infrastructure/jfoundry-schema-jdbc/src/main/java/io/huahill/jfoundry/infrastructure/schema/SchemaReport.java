package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/// Read-only evidence snapshot produced by inspecting a physical database target against a capability contract.
public record SchemaReport(
        SchemaTarget target,
        String capability,
        @Nullable String dialectId,
        @Nullable String databaseVersion,
        int databaseMajorVersion,
        InspectionStatus inspectionStatus,
        List<RequirementFinding> findings,
        List<String> errors,
        boolean mutationAttemptedWithUnknownOutcome
) {

    public SchemaReport {
        Objects.requireNonNull(target, "target must not be null");
        if (capability == null || capability.isBlank()) {
            throw new IllegalArgumentException("capability must not be blank");
        }
        Objects.requireNonNull(inspectionStatus, "inspectionStatus must not be null");
        findings = List.copyOf(Objects.requireNonNull(findings, "findings must not be null"));
        errors = List.copyOf(Objects.requireNonNull(errors, "errors must not be null"));
    }

    public Optional<RequirementFinding> finding(String requirementId) {
        return findings.stream()
                .filter(f -> f.requirement().id().equals(requirementId))
                .findFirst();
    }

    public long missingCount(RequirementNecessity necessity) {
        return findings.stream()
                .filter(f -> f.requirement().necessity() == necessity && f.status() == RequirementStatus.MISSING)
                .count();
    }

    public long unsatisfiedCount(RequirementNecessity necessity) {
        return findings.stream()
                .filter(f -> f.requirement().necessity() == necessity && f.status() != RequirementStatus.SATISFIED)
                .count();
    }

    public long conflictCount() {
        return findings.stream().filter(f -> f.status() == RequirementStatus.CONFLICT).count();
    }

    public long unknownCount() {
        return findings.stream().filter(f -> f.status() == RequirementStatus.UNKNOWN).count();
    }

    public boolean isAllSatisfied() {
        return inspectionStatus == InspectionStatus.INSPECTED
                && errors.isEmpty()
                && !mutationAttemptedWithUnknownOutcome
                && findings.stream().allMatch(f -> f.status() == RequirementStatus.SATISFIED);
    }

    public SchemaReport withMutationUnknownOutcome(String errorMessage) {
        var nextErrors = new java.util.ArrayList<>(errors);
        if (errorMessage != null && !errorMessage.isBlank()) {
            nextErrors.add(errorMessage);
        }
        return new SchemaReport(
                target, capability, dialectId, databaseVersion, databaseMajorVersion,
                InspectionStatus.INCOMPLETE, findings, nextErrors, true);
    }
}
