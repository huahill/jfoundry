package io.huahill.jfoundry.infrastructure.workflow.helidon;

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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HelidonWorkflowConfigTest {

    @Test
    void bindsDefaultsAndValidCustomValues() {
        var defaults = HelidonWorkflowConfig.from(mapConfig(Map.of()));
        assertThat(defaults.tablePrefix()).isEqualTo("jfoundry_");
        assertThat(defaults.lease()).isEqualTo(Duration.ofSeconds(60));
        assertThat(defaults.workerEnabled()).isFalse();
        assertThat(defaults.workerCapacity()).isEqualTo(4);
        assertThat(defaults.workerInterval()).isEqualTo(Duration.ofSeconds(1));

        var custom = HelidonWorkflowConfig.from(mapConfig(Map.of(
                "jfoundry.workflow.table-prefix", "ci_",
                "jfoundry.workflow.lease", "2m",
                "jfoundry.workflow.worker.enabled", "true",
                "jfoundry.workflow.worker.capacity", "8",
                "jfoundry.workflow.worker.interval", "PT0.25S")));
        assertThat(custom.tablePrefix()).isEqualTo("ci_");
        assertThat(custom.lease()).isEqualTo(Duration.ofMinutes(2));
        assertThat(custom.workerEnabled()).isTrue();
        assertThat(custom.workerCapacity()).isEqualTo(8);
        assertThat(custom.workerInterval()).isEqualTo(Duration.ofMillis(250));
    }

    @Test
    void rejectsInvalidValuesAndUnknownOrFlattenedKeys() {
        List<Map<String, String>> invalidCases = List.of(
                Map.of("jfoundry.workflow.table-prefix", "123_bad"),
                Map.of("jfoundry.workflow.table-prefix", "bad-prefix"),
                Map.of("jfoundry.workflow.lease", "0s"),
                Map.of("jfoundry.workflow.lease", "-5s"),
                Map.of("jfoundry.workflow.lease", "not-a-duration"),
                Map.of("jfoundry.workflow.worker.capacity", "0"),
                Map.of("jfoundry.workflow.worker.interval", "0ms"),
                Map.of("jfoundry.workflow.worker.interval", "500ns"),
                Map.of("jfoundry.workflow.worker-enabled", "true"),
                Map.of("jfoundry.workflow.worker-capacity", "8"),
                Map.of("jfoundry.workflow.lease-duration", "30s"));

        for (Map<String, String> values : invalidCases) {
            assertThatThrownBy(() -> HelidonWorkflowConfig.from(mapConfig(values)))
                    .as("Expected failure for %s", values)
                    .isInstanceOf(IllegalArgumentException.class);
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
                if (raw == null) {
                    return Optional.empty();
                }
                if (propertyType == String.class) {
                    return Optional.of((T) raw);
                }
                if (propertyType == Boolean.class) {
                    return Optional.of((T) Boolean.valueOf(raw));
                }
                if (propertyType == Integer.class) {
                    return Optional.of((T) Integer.valueOf(raw));
                }
                throw new UnsupportedOperationException("Unsupported type: " + propertyType);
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
