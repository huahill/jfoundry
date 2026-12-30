package io.huahill.jfoundry.infrastructure.schema;

import java.util.List;
import java.util.Objects;

/// Final startup readiness decision derived strictly from observed {@link SchemaReport} evidence.
public record SchemaVerificationResult(
        SchemaTarget target,
        String capability,
        Verdict verdict,
        List<RequirementFinding> blockingFindings,
        List<RequirementFinding> warningFindings,
        List<RequirementFinding> infoFindings,
        List<String> blockingErrors
) {

    public enum Verdict {
        /// All required and recommended checks passed.
        PASS,
        /// Required checks passed, but one or more recommended checks are unsatisfied in non-strict mode.
        WARN,
        /// One or more required checks (or recommended checks in strict mode) failed, or errors occurred.
        FAIL
    }

    public SchemaVerificationResult {
        Objects.requireNonNull(target, "target must not be null");
        if (capability == null || capability.isBlank()) {
            throw new IllegalArgumentException("capability must not be blank");
        }
        Objects.requireNonNull(verdict, "verdict must not be null");
        blockingFindings = List.copyOf(Objects.requireNonNull(blockingFindings, "blockingFindings must not be null"));
        warningFindings = List.copyOf(Objects.requireNonNull(warningFindings, "warningFindings must not be null"));
        infoFindings = List.copyOf(Objects.requireNonNull(infoFindings, "infoFindings must not be null"));
        blockingErrors = List.copyOf(Objects.requireNonNull(blockingErrors, "blockingErrors must not be null"));
    }

    /// Returns {@code true} only if the application may become ready and start background workers.
    public boolean allowStartup() {
        return verdict != Verdict.FAIL;
    }
}
