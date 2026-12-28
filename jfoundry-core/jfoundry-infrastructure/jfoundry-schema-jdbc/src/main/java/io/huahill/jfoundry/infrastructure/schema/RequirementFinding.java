package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/// Inspection evidence for a single {@link SchemaRequirement}.
public record RequirementFinding(
        SchemaRequirement requirement,
        RequirementStatus status,
        String detail,
        @Nullable String matchedPhysicalName,
        @Nullable String remediationScript,
        @Nullable String nextAction
) {

    public RequirementFinding {
        Objects.requireNonNull(requirement, "requirement must not be null");
        Objects.requireNonNull(status, "status must not be null");
        if (detail == null || detail.isBlank()) {
            throw new IllegalArgumentException("detail must not be blank");
        }
    }

    public static RequirementFinding satisfied(SchemaRequirement requirement, String physicalName, String detail) {
        return new RequirementFinding(requirement, RequirementStatus.SATISFIED, detail, physicalName, null, null);
    }

    public static RequirementFinding missing(SchemaRequirement requirement, String detail,
                                             @Nullable String remediationScript, @Nullable String nextAction) {
        return new RequirementFinding(requirement, RequirementStatus.MISSING, detail, null, remediationScript, nextAction);
    }

    public static RequirementFinding conflict(SchemaRequirement requirement, @Nullable String physicalName,
                                              String detail, String nextAction) {
        return new RequirementFinding(requirement, RequirementStatus.CONFLICT, detail, physicalName, null, nextAction);
    }

    public static RequirementFinding unknown(SchemaRequirement requirement, String detail, String nextAction) {
        return new RequirementFinding(requirement, RequirementStatus.UNKNOWN, detail, null, null, nextAction);
    }
}
