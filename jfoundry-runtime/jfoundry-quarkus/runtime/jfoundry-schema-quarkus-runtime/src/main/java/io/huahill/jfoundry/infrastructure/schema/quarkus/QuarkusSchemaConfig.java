package io.huahill.jfoundry.infrastructure.schema.quarkus;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/// SmallRye {@code @ConfigMapping} for {@code jfoundry.schema.*} in Quarkus.
@ConfigMapping(prefix = "jfoundry.schema")
public interface QuarkusSchemaConfig {

    Migration migration();

    Validation validation();

    @WithDefault("jfoundry_")
    String tablePrefix();

    @WithDefault("PT30S")
    Duration lockTimeout();

    @WithDefault("PT120S")
    Duration statementTimeout();

    Map<String, CapabilityOverrideConfig> capabilities();

    interface Migration {
        @WithDefault("MANUAL")
        String mode();
    }

    interface Validation {
        @WithDefault("false")
        boolean failOnRecommended();
    }

    interface CapabilityOverrideConfig {
        CapabilityMigration migration();

        CapabilityValidation validation();
    }

    interface CapabilityMigration {
        Optional<String> mode();
    }

    interface CapabilityValidation {
        Optional<Boolean> failOnRecommended();
    }

    /// Validates and converts Quarkus schema configuration into an immutable {@link SchemaPolicy}.
    static SchemaPolicy toPolicy(QuarkusSchemaConfig config) {
        Objects.requireNonNull(config, "config must not be null");
        TablePrefix.validate(config.tablePrefix());
        if (config.lockTimeout() == null || !config.lockTimeout().isPositive()) {
            throw new IllegalArgumentException("jfoundry.schema.lock-timeout must be positive");
        }
        if (config.statementTimeout() == null || !config.statementTimeout().isPositive()) {
            throw new IllegalArgumentException("jfoundry.schema.statement-timeout must be positive");
        }
        MigrationMode globalMode = MigrationMode.parse(config.migration().mode());
        boolean globalStrict = config.validation().failOnRecommended();
        var overrides = new LinkedHashMap<String, SchemaPolicy.CapabilityOverride>();
        for (var entry : config.capabilities().entrySet()) {
            var cap = entry.getValue();
            MigrationMode capMode = cap.migration().mode().map(MigrationMode::parse).orElse(null);
            Boolean capStrict = cap.validation().failOnRecommended().orElse(null);
            overrides.put(entry.getKey(), new SchemaPolicy.CapabilityOverride(capMode, capStrict));
        }
        return new SchemaPolicy(globalMode, globalStrict, overrides);
    }
}
