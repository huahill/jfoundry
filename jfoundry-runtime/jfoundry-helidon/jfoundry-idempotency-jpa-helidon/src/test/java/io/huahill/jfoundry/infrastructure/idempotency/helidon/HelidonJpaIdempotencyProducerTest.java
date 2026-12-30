package io.huahill.jfoundry.infrastructure.idempotency.helidon;

import jakarta.enterprise.context.Dependent;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigValue;
import org.eclipse.microprofile.config.spi.ConfigSource;
import org.eclipse.microprofile.config.spi.Converter;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HelidonJpaIdempotencyProducerTest {

    record Summary(String id, String status) {
    }

    @Test
    void usesDependentScopeForNativeCdiCompatibility() {
        assertThat(HelidonJpaIdempotencyProducer.class.isAnnotationPresent(Dependent.class)).isTrue();
    }

    @Test
    void bindsDefaultsAndCustomIdempotencyConfiguration() {
        var defaults = HelidonIdempotencyConfig.from(mapConfig(Map.of()));
        assertThat(defaults.tablePrefix()).isEqualTo("jfoundry_");
        assertThat(defaults.defaultLease()).isEqualTo(Duration.ofSeconds(60));
        assertThat(defaults.defaultRetention()).isEqualTo(Duration.ofDays(7));

        var custom = HelidonIdempotencyConfig.from(mapConfig(Map.of(
                "jfoundry.idempotency.table-prefix", "ci_",
                "jfoundry.idempotency.default-lease", "45s",
                "jfoundry.idempotency.default-retention", "PT24H")));
        assertThat(custom.tablePrefix()).isEqualTo("ci_");
        assertThat(custom.defaultLease()).isEqualTo(Duration.ofSeconds(45));
        assertThat(custom.defaultRetention()).isEqualTo(Duration.ofHours(24));
    }

    @Test
    void rejectsInvalidValuesAndUnknownIdempotencyKeys() {
        List<Map<String, String>> invalidCases = List.of(
                Map.of("jfoundry.idempotency.table-prefix", "bad-prefix"),
                Map.of("jfoundry.idempotency.table-prefix", "123_bad"),
                Map.of("jfoundry.idempotency.default-lease", "0s"),
                Map.of("jfoundry.idempotency.default-lease", "-1s"),
                Map.of("jfoundry.idempotency.default-retention", "0s"),
                Map.of("jfoundry.idempotency.lease", "30s"),
                Map.of("jfoundry.idempotency.table-name", "ci_idempotency"));

        for (Map<String, String> values : invalidCases) {
            assertThatThrownBy(() -> HelidonIdempotencyConfig.from(mapConfig(values)))
                    .as("Expected failure for %s", values)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void serializesAndDeserializesLightweightJsonSummaryWithoutJavaSerialization() {
        var serializer = new HelidonJpaIdempotencyProducer.JacksonIdempotencyPayloadSerializer(new ObjectMapper());
        String json = serializer.serialize(new Summary("env-1", "READY"));
        assertThat(json).contains("\"id\":\"env-1\"").contains("\"status\":\"READY\"");
        assertThat(serializer.deserialize(json, Summary.class)).isEqualTo(new Summary("env-1", "READY"));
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
