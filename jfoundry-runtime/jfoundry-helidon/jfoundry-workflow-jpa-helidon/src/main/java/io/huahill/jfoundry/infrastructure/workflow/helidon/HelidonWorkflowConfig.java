package io.huahill.jfoundry.infrastructure.workflow.helidon;

import org.eclipse.microprofile.config.Config;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Validated MicroProfile Config view for {@code jfoundry.workflow.*} in Helidon MP.
///
/// Rejects unknown or flattened keys under {@code jfoundry.workflow.*} and invalid values at startup
/// instead of silently falling back to defaults.
public record HelidonWorkflowConfig(
        String tablePrefix,
        Duration lease,
        boolean workerEnabled,
        int workerCapacity,
        Duration workerInterval
) {

    static final String PREFIX = "jfoundry.workflow.";
    static final String TABLE_PREFIX_KEY = "jfoundry.workflow.table-prefix";
    static final String LEASE_KEY = "jfoundry.workflow.lease";
    static final String WORKER_ENABLED_KEY = "jfoundry.workflow.worker.enabled";
    static final String WORKER_CAPACITY_KEY = "jfoundry.workflow.worker.capacity";
    static final String WORKER_INTERVAL_KEY = "jfoundry.workflow.worker.interval";

    private static final Set<String> KNOWN_KEYS = Set.of(
            TABLE_PREFIX_KEY, LEASE_KEY, WORKER_ENABLED_KEY, WORKER_CAPACITY_KEY, WORKER_INTERVAL_KEY);
    private static final Pattern TABLE_PREFIX_PATTERN = Pattern.compile("(?:[A-Za-z_][A-Za-z_0-9]{0,29})?");
    private static final Pattern SIMPLE_DURATION_PATTERN = Pattern.compile("^(-?\\d+)(ns|ms|s|m|h|d)$");

    public HelidonWorkflowConfig {
        if (tablePrefix == null || !TABLE_PREFIX_PATTERN.matcher(tablePrefix).matches()) {
            throw new IllegalArgumentException(
                    TABLE_PREFIX_KEY + " must be empty or match [A-Za-z_][A-Za-z_0-9]{0,29}: " + tablePrefix);
        }
        if (lease == null || !lease.isPositive()) {
            throw new IllegalArgumentException(LEASE_KEY + " must be a positive duration: " + lease);
        }
        if (workerCapacity < 1) {
            throw new IllegalArgumentException(WORKER_CAPACITY_KEY + " must be at least 1: " + workerCapacity);
        }
        if (workerInterval == null || workerInterval.toMillis() <= 0) {
            throw new IllegalArgumentException(WORKER_INTERVAL_KEY + " must be at least 1ms: " + workerInterval);
        }
    }

    /// Reads and validates all {@code jfoundry.workflow.*} settings from MicroProfile Config.
    public static HelidonWorkflowConfig from(Config config) {
        Objects.requireNonNull(config, "config must not be null");
        for (String name : config.getPropertyNames()) {
            if (name.startsWith(PREFIX) && !KNOWN_KEYS.contains(name)) {
                throw new IllegalArgumentException("Unknown workflow configuration property: " + name);
            }
        }
        String tablePrefix = config.getOptionalValue(TABLE_PREFIX_KEY, String.class).orElse("jfoundry_");
        Duration lease = config.getOptionalValue(LEASE_KEY, String.class)
                .map(raw -> parseDuration(LEASE_KEY, raw))
                .orElse(Duration.ofMinutes(1));
        boolean workerEnabled = config.getOptionalValue(WORKER_ENABLED_KEY, Boolean.class).orElse(false);
        int workerCapacity = config.getOptionalValue(WORKER_CAPACITY_KEY, Integer.class).orElse(4);
        Duration workerInterval = config.getOptionalValue(WORKER_INTERVAL_KEY, String.class)
                .map(raw -> parseDuration(WORKER_INTERVAL_KEY, raw))
                .orElse(Duration.ofSeconds(1));
        return new HelidonWorkflowConfig(tablePrefix, lease, workerEnabled, workerCapacity, workerInterval);
    }

    static Duration parseDuration(String key, String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(key + " must not be blank");
        }
        Matcher simple = SIMPLE_DURATION_PATTERN.matcher(trimmed.toLowerCase(Locale.ROOT));
        if (simple.matches()) {
            long amount = Long.parseLong(simple.group(1));
            return switch (simple.group(2)) {
                case "ns" -> Duration.ofNanos(amount);
                case "ms" -> Duration.ofMillis(amount);
                case "s" -> Duration.ofSeconds(amount);
                case "m" -> Duration.ofMinutes(amount);
                case "h" -> Duration.ofHours(amount);
                case "d" -> Duration.ofDays(amount);
                default -> throw new IllegalArgumentException("Unsupported duration unit in " + key + ": " + raw);
            };
        }
        try {
            return Duration.parse(trimmed);
        } catch (DateTimeParseException failure) {
            throw new IllegalArgumentException("Invalid duration for " + key + ": " + raw, failure);
        }
    }
}
