package io.huahill.jfoundry.infrastructure.schema.helidon;

import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaCapabilities;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import jakarta.enterprise.context.Dependent;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigValue;
import org.eclipse.microprofile.config.spi.ConfigSource;
import org.eclipse.microprofile.config.spi.Converter;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class HelidonSchemaConfigTest {

    @Test
    void usesDependentScopeForNativeCdiCompatibility() {
        assertThat(HelidonSchemaInitializer.class.isAnnotationPresent(Dependent.class)).isTrue();
    }

    @Test
    void bindsDefaultsAndTighteningCapabilityOverrides() {
        var defaults = HelidonSchemaConfig.from(mapConfig(Map.of()));
        assertThat(defaults.policy().mode()).isEqualTo(MigrationMode.MANUAL);
        assertThat(defaults.policy().failOnRecommended()).isFalse();
        assertThat(defaults.tablePrefix()).isEqualTo("jfoundry_");
        assertThat(defaults.lockTimeout()).isEqualTo(Duration.ofSeconds(30));

        var custom = HelidonSchemaConfig.from(mapConfig(Map.of(
                "jfoundry.schema.migration.mode", "AUTO",
                "jfoundry.schema.validation.fail-on-recommended", "false",
                "jfoundry.schema.capabilities.workflow.migration.mode", "MANUAL",
                "jfoundry.schema.capabilities.workflow.validation.fail-on-recommended", "true",
                "jfoundry.schema.lock-timeout", "15s"
        )));
        assertThat(custom.policy().forCapability(SchemaCapabilities.WORKFLOW))
                .isEqualTo(new SchemaPolicy.EffectivePolicy(MigrationMode.MANUAL, true));
        assertThat(custom.policy().forCapability(SchemaCapabilities.OUTBOX))
                .isEqualTo(new SchemaPolicy.EffectivePolicy(MigrationMode.AUTO, false));
        assertThat(custom.lockTimeout()).isEqualTo(Duration.ofSeconds(15));
    }

    @Test
    void rejectsUnknownKeysInvalidModesAndWideningOverrides() {
        for (Map<String, String> invalid : List.of(
                Map.of("jfoundry.schema.unknown", "true"),
                Map.of("jfoundry.schema.migration.mode", "VALIDATE"),
                Map.of("jfoundry.schema.migration.mode", "MANUAL",
                        "jfoundry.schema.capabilities.workflow.migration.mode", "AUTO"),
                Map.of("jfoundry.schema.validation.fail-on-recommended", "true",
                        "jfoundry.schema.capabilities.workflow.validation.fail-on-recommended", "false"),
                Map.of("jfoundry.schema.table-prefix", "bad-prefix"),
                Map.of("jfoundry.schema.lock-timeout", "0s")
        )) {
            assertThatIllegalArgumentException()
                    .as("Expected validation error for %s", invalid)
                    .isThrownBy(() -> HelidonSchemaConfig.from(mapConfig(invalid)));
        }
    }

    private static Config mapConfig(Map<String, String> values) {
        return new Config() {
            @Override
            public <T> T getValue(String propertyName, Class<T> propertyType) {
                return getOptionalValue(propertyName, propertyType).orElseThrow();
            }

            @Override
            public ConfigValue getConfigValue(String propertyName) {
                throw new UnsupportedOperationException();
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> Optional<T> getOptionalValue(String propertyName, Class<T> propertyType) {
                String raw = values.get(propertyName);
                return raw == null ? Optional.empty() : Optional.of((T) raw);
            }

            @Override
            public Iterable<String> getPropertyNames() {
                return values.keySet();
            }

            @Override
            public Iterable<ConfigSource> getConfigSources() {
                return List.of();
            }

            @Override
            public <T> Optional<Converter<T>> getConverter(Class<T> forType) {
                return Optional.empty();
            }

            @Override
            public <T> T unwrap(Class<T> type) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
