package io.huahill.jfoundry.infrastructure.idempotency.quarkus;

import io.smallrye.config.ConfigValidationException;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuarkusIdempotencyConfigTest {

    record Summary(String id, String displayName) {
    }

    @Test
    void bindsDefaultsAndCustomValuesThroughConfigMapping() {
        var defaults = build(Map.of()).getConfigMapping(QuarkusIdempotencyConfig.class);
        QuarkusIdempotencyConfig.validate(defaults);
        assertThat(defaults.tablePrefix()).isEqualTo("jfoundry_");
        assertThat(defaults.defaultLease()).isEqualTo(Duration.ofSeconds(60));
        assertThat(defaults.defaultRetention()).isEqualTo(Duration.ofDays(7));

        var custom = build(Map.of(
                "jfoundry.idempotency.table-prefix", "ci_",
                "jfoundry.idempotency.default-lease", "45s",
                "jfoundry.idempotency.default-retention", "2d")).getConfigMapping(QuarkusIdempotencyConfig.class);
        QuarkusIdempotencyConfig.validate(custom);
        assertThat(custom.tablePrefix()).isEqualTo("ci_");
        assertThat(custom.defaultLease()).isEqualTo(Duration.ofSeconds(45));
        assertThat(custom.defaultRetention()).isEqualTo(Duration.ofDays(2));
    }

    @Test
    void rejectsUnknownOrFlattenedIdempotencyKeys() {
        for (String unknownKey : List.of(
                "jfoundry.idempotency.lease",
                "jfoundry.idempotency.retention",
                "jfoundry.idempotency.table-name")) {
            assertThatThrownBy(() -> build(Map.of(unknownKey, "30s")))
                    .isInstanceOf(ConfigValidationException.class);
        }
    }

    @Test
    void rejectsInvalidIdempotencyValues() {
        List<Map<String, String>> invalidCases = List.of(
                Map.of("jfoundry.idempotency.table-prefix", "bad-prefix"),
                Map.of("jfoundry.idempotency.table-prefix", "123_bad"),
                Map.of("jfoundry.idempotency.default-lease", "0s"),
                Map.of("jfoundry.idempotency.default-lease", "-5s"),
                Map.of("jfoundry.idempotency.default-retention", "0s"),
                Map.of("jfoundry.idempotency.default-retention", "-1m"));

        for (Map<String, String> values : invalidCases) {
            var config = build(values).getConfigMapping(QuarkusIdempotencyConfig.class);
            assertThatThrownBy(() -> QuarkusIdempotencyConfig.validate(config))
                    .as("Expected validation failure for %s", values)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void serializesLightweightJsonSummaryWithoutJavaSerialization() {
        var serializer = new QuarkusJpaIdempotencyProducer.JacksonIdempotencyPayloadSerializer(new ObjectMapper());
        String json = serializer.serialize(new Summary("e-1", "prod"));
        assertThat(json).contains("\"id\":\"e-1\"").contains("\"displayName\":\"prod\"");
        assertThat(serializer.deserialize(json, Summary.class)).isEqualTo(new Summary("e-1", "prod"));
    }

    private static SmallRyeConfig build(Map<String, String> values) {
        return new SmallRyeConfigBuilder()
                .addDiscoveredConverters()
                .withSources(new PropertiesConfigSource(values, "test"))
                .withMapping(QuarkusIdempotencyConfig.class)
                .build();
    }
}
