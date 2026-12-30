package io.huahill.jfoundry.infrastructure.schema;

import java.util.List;
import java.util.Objects;

/// Renders unified schema diagnostics for startup logs, CI checks, and DBA review plans.
///
/// Output never includes JDBC connection strings, credentials, or business table data.
public final class SchemaReportRenderer {

    private SchemaReportRenderer() {
    }

    /// Renders a human-readable diagnostic summary suitable for startup logs and CI output.
    public static String renderText(SchemaReport report,
                                    MigrationPlan plan,
                                    SchemaVerificationResult verification) {
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(plan, "plan must not be null");
        Objects.requireNonNull(verification, "verification must not be null");

        var sb = new StringBuilder();
        sb.append("[JFoundry Schema] capability=").append(report.capability())
                .append(" target=").append(report.target().targetId())
                .append(" prefix=").append(report.target().tablePrefix())
                .append(" dialect=").append(report.dialectId() != null ? report.dialectId() : "unknown")
                .append(" status=").append(report.inspectionStatus())
                .append(" verdict=").append(verification.verdict())
                .append('\n');

        for (String error : verification.blockingErrors()) {
            sb.append("  ERROR: ").append(error).append('\n');
        }
        appendFindings(sb, "BLOCKING", verification.blockingFindings());
        appendFindings(sb, "WARNING", verification.warningFindings());
        appendFindings(sb, "INFO", verification.infoFindings());

        for (PlannedStep step : plan.steps()) {
            if (step.disposition() != PlannedStepDisposition.SKIP_ALREADY_SATISFIED) {
                sb.append("  PLAN [").append(step.disposition()).append("] ")
                        .append(step.step().id()).append(" (").append(step.step().version())
                        .append(", ").append(step.step().authorization()).append("): ")
                        .append(step.reason()).append('\n');
            }
        }
        return sb.toString();
    }

    /// Renders a compact, structured JSON report for CI tooling and health endpoints without external dependencies.
    public static String renderJson(SchemaReport report,
                                    MigrationPlan plan,
                                    SchemaVerificationResult verification) {
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(plan, "plan must not be null");
        Objects.requireNonNull(verification, "verification must not be null");

        var sb = new StringBuilder();
        sb.append('{');
        field(sb, "capability", report.capability()).append(',');
        field(sb, "targetId", report.target().targetId()).append(',');
        field(sb, "tablePrefix", report.target().tablePrefix()).append(',');
        field(sb, "dialect", report.dialectId()).append(',');
        field(sb, "inspectionStatus", report.inspectionStatus().name()).append(',');
        field(sb, "verdict", verification.verdict().name()).append(',');
        sb.append("\"allowStartup\":").append(verification.allowStartup()).append(',');
        sb.append("\"missingRequired\":").append(report.missingCount(RequirementNecessity.REQUIRED)).append(',');
        sb.append("\"missingRecommended\":").append(report.missingCount(RequirementNecessity.RECOMMENDED)).append(',');
        sb.append("\"pendingMigrations\":").append(plan.steps().stream()
                .filter(s -> s.disposition() != PlannedStepDisposition.SKIP_ALREADY_SATISFIED).count()).append(',');
        sb.append("\"errors\":[");
        for (int i = 0; i < verification.blockingErrors().size(); i++) {
            if (i > 0) sb.append(',');
            quote(sb, verification.blockingErrors().get(i));
        }
        sb.append("],\"findings\":[");
        boolean firstFinding = true;
        for (RequirementFinding finding : report.findings()) {
            if (finding.status() == RequirementStatus.SATISFIED) continue;
            if (!firstFinding) sb.append(',');
            firstFinding = false;
            sb.append('{');
            field(sb, "id", finding.requirement().id()).append(',');
            field(sb, "necessity", finding.requirement().necessity().name()).append(',');
            field(sb, "status", finding.status().name()).append(',');
            field(sb, "detail", finding.detail()).append(',');
            field(sb, "impact", finding.requirement().impact()).append(',');
            field(sb, "remediationScript", finding.remediationScript()).append(',');
            field(sb, "nextAction", finding.nextAction());
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    /// Exports a DBA-reviewable SQL script containing only unsatisfied steps rendered for the target's prefix.
    public static String renderDbaPlanSql(SchemaDefinition definition,
                                          SchemaReport report,
                                          MigrationPlan plan,
                                          ClassLoader classLoader) {
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(report, "report must not be null");
        Objects.requireNonNull(plan, "plan must not be null");
        Objects.requireNonNull(classLoader, "classLoader must not be null");

        var sb = new StringBuilder();
        sb.append("-- JFoundry DBA Schema Plan\n");
        sb.append("-- Capability: ").append(definition.capability()).append('\n');
        sb.append("-- Target: ").append(report.target().targetId())
                .append(" (prefix=").append(report.target().tablePrefix()).append(")\n");
        sb.append("-- Dialect: ").append(report.dialectId() != null ? report.dialectId() : "unknown").append('\n');
        if (report.target().schema() != null) {
            sb.append("-- Schema: ").append(report.target().schema()).append('\n');
        }
        sb.append('\n');

        boolean anySql = false;
        for (PlannedStep planned : plan.steps()) {
            if (planned.disposition() == PlannedStepDisposition.SKIP_ALREADY_SATISFIED) {
                continue;
            }
            MigrationStep step = planned.step();
            sb.append("-- Step: ").append(step.id())
                    .append(" [version=").append(step.version())
                    .append(", necessity=").append(step.necessity())
                    .append(", authorization=").append(step.authorization())
                    .append(", disposition=").append(planned.disposition()).append("]\n");
            sb.append("-- Reason: ").append(planned.reason()).append('\n');
            var scriptOpt = step.scriptFor(report.dialectId());
            if (planned.disposition() == PlannedStepDisposition.BLOCKED_CONFLICT
                    || planned.disposition() == PlannedStepDisposition.BLOCKED_UNKNOWN) {
                sb.append("-- MANUAL INVESTIGATION REQUIRED: ").append(step.manualInstructions()).append("\n\n");
                continue;
            }
            if (scriptOpt.isPresent()) {
                DialectScript script = scriptOpt.get();
                if (!script.transactional()) {
                    sb.append("-- NOTE: Execute outside a transaction block.\n");
                }
                sb.append("-- Resource: ").append(script.resourcePath())
                        .append(" (sha256=").append(script.sha256()).append(")\n");
                String raw = SqlScriptResources.loadAndVerify(script, classLoader);
                String rendered = SqlScriptResources.renderForPrefix(raw, report.target().tablePrefix());
                sb.append(rendered.trim()).append("\n\n");
                anySql = true;
            } else {
                sb.append("-- Manual action: ").append(step.manualInstructions()).append("\n\n");
            }
        }
        if (!anySql) {
            sb.append("-- No executable SQL statements required.\n");
        }
        return sb.toString();
    }

    private static void appendFindings(StringBuilder sb, String level, List<RequirementFinding> findings) {
        for (RequirementFinding finding : findings) {
            sb.append("  ").append(level).append(" [").append(finding.status()).append("] ")
                    .append(finding.requirement().id()).append(" (").append(finding.requirement().necessity())
                    .append("): ").append(finding.detail())
                    .append(" | impact: ").append(finding.requirement().impact());
            if (finding.remediationScript() != null) {
                sb.append(" | script: ").append(finding.remediationScript());
            }
            if (finding.nextAction() != null) {
                sb.append(" | next: ").append(finding.nextAction());
            }
            sb.append('\n');
        }
    }

    private static StringBuilder field(StringBuilder sb, String key, String value) {
        quote(sb, key).append(':');
        if (value == null) {
            sb.append("null");
        } else {
            quote(sb, value);
        }
        return sb;
    }

    private static StringBuilder quote(StringBuilder sb, String raw) {
        sb.append('"');
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        sb.append('"');
        return sb;
    }
}
