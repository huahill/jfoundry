package io.huahill.jfoundry.infrastructure.idempotency.quarkus;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/// SmallRye {@code @ConfigMapping} for {@code jfoundry.idempotency.*} in Quarkus.
///
/// Unknown or flattened keys under {@code jfoundry.idempotency.*} fail startup via SmallRye Config
/// mapping validation instead of silently falling back to defaults.
@ConfigMapping(prefix = "jfoundry.idempotency")
public interface QuarkusIdempotencyConfig {

    Pattern TABLE_NAME_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z_0-9]{0,63}");

    /// Physical JDBC table name for idempotency records.
    @WithDefault("jfoundry_idempotency_record")
    String tableName();

    /// Default positive lease duration for {@code IN_PROGRESS} claims.
    @WithDefault("PT60S")
    Duration defaultLease();

    /// Default positive retention duration for terminal records.
    @WithDefault("P7D")
    Duration defaultRetention();

    /// Validates bound idempotency configuration values fail-fast at startup.
    static void validate(QuarkusIdempotencyConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        String tableName = config.tableName();
        if (tableName == null || !TABLE_NAME_PATTERN.matcher(tableName).matches()) {
            throw new IllegalArgumentException(
                    "jfoundry.idempotency.table-name must match [A-Za-z_][A-Za-z_0-9]{0,63}: " + tableName);
        }
        Duration lease = config.defaultLease();
        if (lease == null || !lease.isPositive()) {
            throw new IllegalArgumentException(
                    "jfoundry.idempotency.default-lease must be a positive duration: " + lease);
        }
        Duration retention = config.defaultRetention();
        if (retention == null || !retention.isPositive()) {
            throw new IllegalArgumentException(
                    "jfoundry.idempotency.default-retention must be a positive duration: " + retention);
        }
    }
}
