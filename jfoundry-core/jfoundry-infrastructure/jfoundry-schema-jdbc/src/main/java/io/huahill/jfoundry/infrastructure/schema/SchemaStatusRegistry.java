package io.huahill.jfoundry.infrastructure.schema;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/// Thread-safe snapshot of the latest schema verification outcomes for logging, health checks,
/// low-cardinality metrics, and programmatic inspection.
public final class SchemaStatusRegistry {

    private final Map<String, SchemaManager.SchemaCheckOutcome> outcomes = new ConcurrentHashMap<>();

    public void record(SchemaManager.SchemaCheckOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome must not be null");
        String key = outcome.report().capability() + ":" + outcome.report().target().targetId();
        outcomes.put(key, outcome);
    }

    public List<SchemaManager.SchemaCheckOutcome> outcomes() {
        return List.copyOf(outcomes.values());
    }

    public List<SchemaManager.SchemaCheckOutcome> forCapability(String capability) {
        Objects.requireNonNull(capability, "capability must not be null");
        return outcomes.values().stream()
                .filter(o -> capability.equals(o.report().capability()))
                .toList();
    }

    public Set<String> capabilities() {
        return outcomes.values().stream()
                .map(o -> o.report().capability())
                .collect(Collectors.toUnmodifiableSet());
    }

    public SchemaVerificationResult.Verdict overallVerdict() {
        boolean hasWarn = false;
        for (var outcome : outcomes.values()) {
            var v = outcome.verification().verdict();
            if (v == SchemaVerificationResult.Verdict.FAIL) {
                return SchemaVerificationResult.Verdict.FAIL;
            }
            if (v == SchemaVerificationResult.Verdict.WARN) {
                hasWarn = true;
            }
        }
        return hasWarn ? SchemaVerificationResult.Verdict.WARN : SchemaVerificationResult.Verdict.PASS;
    }

    public boolean isReady() {
        return overallVerdict() != SchemaVerificationResult.Verdict.FAIL;
    }

    /// Low-cardinality count aggregated by capability (never tagged by tenant id).
    public long missingRequiredCount(String capability) {
        return forCapability(capability).stream()
                .mapToLong(o -> o.report().unsatisfiedCount(RequirementNecessity.REQUIRED))
                .sum();
    }

    /// Low-cardinality count aggregated by capability (never tagged by tenant id).
    public long missingRecommendedCount(String capability) {
        return forCapability(capability).stream()
                .mapToLong(o -> o.report().unsatisfiedCount(RequirementNecessity.RECOMMENDED))
                .sum();
    }

    /// Low-cardinality count of pending (non-skipped) migration steps aggregated by capability.
    public long pendingMigrationCount(String capability) {
        return forCapability(capability).stream()
                .mapToLong(o -> o.plan().steps().stream()
                        .filter(s -> s.disposition() != PlannedStepDisposition.SKIP_ALREADY_SATISFIED)
                        .count())
                .sum();
    }

    public String renderTextSummary() {
        var sb = new StringBuilder();
        for (var outcome : outcomes()) {
            sb.append(SchemaReportRenderer.renderText(outcome.report(), outcome.plan(), outcome.verification()));
        }
        return sb.toString();
    }
}
