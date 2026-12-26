package io.huahill.jfoundry.infrastructure.idempotency.helidon;

import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.infrastructure.idempotency.jdbc.JdbcIdempotencyStore;
import org.eclipse.microprofile.config.Config;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Validated MicroProfile Config view for {@code jfoundry.idempotency.*} in Helidon MP.
///
/// Rejects unknown or flattened keys under {@code jfoundry.idempotency.*} and invalid values at startup.
public record HelidonIdempotencyConfig(
        String tableName,
        Duration defaultLease,
        Duration defaultRetention
) {

    static final String PREFIX = "jfoundry.idempotency.";
    static final String TABLE_NAME_KEY = "jfoundry.idempotency.table-name";
    static final String DEFAULT_LEASE_KEY = "jfoundry.idempotency.default-lease";
    static final String DEFAULT_RETENTION_KEY = "jfoundry.idempotency.default-retention";

    private static final Set<String> KNOWN_KEYS = Set.of(
            TABLE_NAME_KEY, DEFAULT_LEASE_KEY, DEFAULT_RETENTION_KEY);
    private static final Pattern TABLE_NAME_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z_0-9]{0,63}");
    private static final Pattern SIMPLE_DURATION_PATTERN = Pattern.compile("^(-?\\d+)(ns|ms|s|m|h|d)$");

    public HelidonIdempotencyConfig {
        if (tableName == null || !TABLE_NAME_PATTERN.matcher(tableName).matches()) {
            throw new IllegalArgumentException(
                    TABLE_NAME_KEY + " must match [A-Za-z_][A-Za-z_0-9]{0,63}: " + tableName);
        }
        if (defaultLease == null || !defaultLease.isPositive()) {
            throw new IllegalArgumentException(
                    DEFAULT_LEASE_KEY + " must be a positive duration: " + defaultLease);
        }
        if (defaultRetention == null || !defaultRetention.isPositive()) {
            throw new IllegalArgumentException(
                    DEFAULT_RETENTION_KEY + " must be a positive duration: " + defaultRetention);
        }
    }

    /// Reads and validates all {@code jfoundry.idempotency.*} settings from MicroProfile Config.
    public static HelidonIdempotencyConfig from(Config config) {
        Objects.requireNonNull(config, "config must not be null");
        for (String name : config.getPropertyNames()) {
            if (name.startsWith(PREFIX) && !KNOWN_KEYS.contains(name)) {
                throw new IllegalArgumentException("Unknown idempotency configuration property: " + name);
            }
        }
        String tableName = config.getOptionalValue(TABLE_NAME_KEY, String.class)
                .orElse(JdbcIdempotencyStore.DEFAULT_TABLE_NAME);
        Duration defaultLease = config.getOptionalValue(DEFAULT_LEASE_KEY, String.class)
                .map(raw -> parseDuration(DEFAULT_LEASE_KEY, raw))
                .orElse(IdempotencyExecutor.DEFAULT_LEASE);
        Duration defaultRetention = config.getOptionalValue(DEFAULT_RETENTION_KEY, String.class)
                .map(raw -> parseDuration(DEFAULT_RETENTION_KEY, raw))
                .orElse(IdempotencyExecutor.DEFAULT_RETENTION);
        return new HelidonIdempotencyConfig(tableName, defaultLease, defaultRetention);
    }

    private static Duration parseDuration(String key, String raw) {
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
