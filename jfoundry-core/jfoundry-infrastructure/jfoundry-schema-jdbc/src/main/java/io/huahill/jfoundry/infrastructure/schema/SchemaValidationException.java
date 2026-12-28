package io.huahill.jfoundry.infrastructure.schema;

import java.util.Objects;

/// Thrown when final schema verification fails and startup must be blocked.
public final class SchemaValidationException extends RuntimeException {

    private final SchemaReport report;
    private final MigrationPlan plan;
    private final SchemaVerificationResult verification;

    public SchemaValidationException(SchemaReport report,
                                     MigrationPlan plan,
                                     SchemaVerificationResult verification) {
        super(SchemaReportRenderer.renderText(
                Objects.requireNonNull(report, "report must not be null"),
                Objects.requireNonNull(plan, "plan must not be null"),
                Objects.requireNonNull(verification, "verification must not be null")));
        this.report = report;
        this.plan = plan;
        this.verification = verification;
    }

    public SchemaReport report() {
        return report;
    }

    public MigrationPlan plan() {
        return plan;
    }

    public SchemaVerificationResult verification() {
        return verification;
    }
}
