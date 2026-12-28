package io.huahill.jfoundry.infrastructure.schema.helidon;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import org.eclipse.microprofile.config.Config;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/// Validated MicroProfile Config view for {@code jfoundry.schema.*} in Helidon MP.
public record HelidonSchemaConfig(
        SchemaPolicy policy,
        String tablePrefix,
        Duration lockTimeout,
        Duration statementTimeout
) {

    static final String PREFIX = "jfoundry.schema.";
    static final String MIGRATION_MODE_KEY = "jfoundry.schema.migration.mode";
    static final String FAIL_ON_RECOMMENDED_KEY = "jfoundry.schema.validation.fail-on-recommended";
    static final String TABLE_PREFIX_KEY = "jfoundry.schema.table-prefix";
    static final String LOCK_TIMEOUT_KEY = "jfoundry.schema.lock-timeout";
    static final String STATEMENT_TIMEOUT_KEY = "jfoundry.schema.statement-timeout";
    static final String CAPABILITIES_PREFIX = "jfoundry.schema.capabilities.";

    private static final Set<String> KNOWN_TOP_KEYS = Set.of(
            MIGRATION_MODE_KEY, FAIL_ON_RECOMMENDED_KEY, TABLE_PREFIX_KEY, LOCK_TIMEOUT_KEY, STATEMENT_TIMEOUT_KEY);
    private static final Pattern SIMPLE_DURATION_PATTERN = Pattern.compile("^(-?\\d+)(ns|ms|s|m|h|d)$");

    public HelidonSchemaConfig {
        Objects.requireNonNull(policy, "policy must not be null");
        tablePrefix = TablePrefix.validate(tablePrefix);
        if (lockTimeout == null || !lockTimeout.isPositive()) {
            throw new IllegalArgumentException(LOCK_TIMEOUT_KEY + " must be positive: " + lockTimeout);
        }
        if (statementTimeout == null || !statementTimeout.isPositive()) {
            throw new IllegalArgumentException(STATEMENT_TIMEOUT_KEY + " must be positive: " + statementTimeout);
        }
    }

    public static HelidonSchemaConfig from(Config config) {
        Objects.requireNonNull(config, "config must not be null");
        var capModes = new LinkedHashMap<String, MigrationMode>();
        var capStrict = new LinkedHashMap<String, Boolean>();

        for (String name : config.getPropertyNames()) {
            if (!name.startsWith(PREFIX)) {
                continue;
            }
            if (KNOWN_TOP_KEYS.contains(name)) {
                continue;
            }
            if (name.startsWith(CAPABILITIES_PREFIX)) {
                String rest = name.substring(CAPABILITIES_PREFIX.length());
                if (rest.endsWith(".migration.mode")) {
                    String cap = rest.substring(0, rest.length() - ".migration.mode".length());
                    if (!cap.isBlank() && !cap.contains(".")) {
                        config.getOptionalValue(name, String.class)
                                .ifPresent(v -> capModes.put(cap, MigrationMode.parse(v)));
                        continue;
                    }
                } else if (rest.endsWith(".validation.fail-on-recommended")) {
                    String cap = rest.substring(0, rest.length() - ".validation.fail-on-recommended".length());
                    if (!cap.isBlank() && !cap.contains(".")) {
                        config.getOptionalValue(name, String.class)
                                .ifPresent(v -> capStrict.put(cap, parseBoolean(name, v)));
                        continue;
                    }
                }
            }
            throw new IllegalArgumentException("Unknown schema configuration property: " + name);
        }

        MigrationMode mode = config.getOptionalValue(MIGRATION_MODE_KEY, String.class)
                .map(MigrationMode::parse)
                .orElse(MigrationMode.MANUAL);
        boolean failOnRecommended = config.getOptionalValue(FAIL_ON_RECOMMENDED_KEY, String.class)
                .map(v -> parseBoolean(FAIL_ON_RECOMMENDED_KEY, v))
                .orElse(false);
        String tablePrefix = config.getOptionalValue(TABLE_PREFIX_KEY, String.class).orElse(TablePrefix.DEFAULT);
        Duration lockTimeout = config.getOptionalValue(LOCK_TIMEOUT_KEY, String.class)
                .map(v -> parseDuration(LOCK_TIMEOUT_KEY, v))
                .orElse(Duration.ofSeconds(30));
        Duration statementTimeout = config.getOptionalValue(STATEMENT_TIMEOUT_KEY, String.class)
                .map(v -> parseDuration(STATEMENT_TIMEOUT_KEY, v))
                .orElse(Duration.ofSeconds(120));

        var overrides = new LinkedHashMap<String, SchemaPolicy.CapabilityOverride>();
        for (String cap : capModes.keySet()) {
            overrides.put(cap, new SchemaPolicy.CapabilityOverride(capModes.get(cap), capStrict.get(cap)));
        }
        for (String cap : capStrict.keySet()) {
            overrides.putIfAbsent(cap, new SchemaPolicy.CapabilityOverride(null, capStrict.get(cap)));
        }

        return new HelidonSchemaConfig(
                new SchemaPolicy(mode, failOnRecommended, overrides),
                tablePrefix,
                lockTimeout,
                statementTimeout);
    }

    private static boolean parseBoolean(String key, String raw) {
        String trimmed = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("true".equals(trimmed)) return true;
        if ("false".equals(trimmed)) return false;
        throw new IllegalArgumentException("Invalid boolean for " + key + ": " + raw);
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
