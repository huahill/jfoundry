package io.huahill.jfoundry.infrastructure.workflow.quarkus;

import io.smallrye.config.ConfigValidationException;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuarkusWorkflowConfigTest {

    @Test
    void bindsDefaultsAndValidCustomValuesThroughConfigMapping() {
        var defaults = build(Map.of()).getConfigMapping(QuarkusWorkflowConfig.class);
        QuarkusWorkflowConfig.validate(defaults);
        assertThat(defaults.tablePrefix()).isEqualTo("jfoundry_");
        assertThat(defaults.lease()).isEqualTo(Duration.ofSeconds(60));
        assertThat(defaults.worker().enabled()).isFalse();
        assertThat(defaults.worker().capacity()).isEqualTo(4);
        assertThat(defaults.worker().interval()).isEqualTo(Duration.ofSeconds(1));

        var custom = build(Map.of(
                "jfoundry.workflow.table-prefix", "ci_",
                "jfoundry.workflow.lease", "2m",
                "jfoundry.workflow.worker.enabled", "true",
                "jfoundry.workflow.worker.capacity", "8",
                "jfoundry.workflow.worker.interval", "250ms")).getConfigMapping(QuarkusWorkflowConfig.class);
        QuarkusWorkflowConfig.validate(custom);
        assertThat(custom.tablePrefix()).isEqualTo("ci_");
        assertThat(custom.lease()).isEqualTo(Duration.ofMinutes(2));
        assertThat(custom.worker().enabled()).isTrue();
        assertThat(custom.worker().capacity()).isEqualTo(8);
        assertThat(custom.worker().interval()).isEqualTo(Duration.ofMillis(250));
    }

    @Test
    void rejectsFlattenedOrUnknownWorkflowKeysAtConfigBindTime() {
        for (String unknownKey : List.of(
                "jfoundry.workflow.worker-enabled",
                "jfoundry.workflow.worker-capacity",
                "jfoundry.workflow.lease-duration")) {
            assertThatThrownBy(() -> build(Map.of(unknownKey, "true")))
                    .isInstanceOf(ConfigValidationException.class);
        }
    }

    @Test
    void rejectsInvalidWorkflowPropertyValues() {
        List<Map<String, String>> invalidCases = List.of(
                Map.of("jfoundry.workflow.table-prefix", "123_bad"),
                Map.of("jfoundry.workflow.table-prefix", "bad-prefix"),
                Map.of("jfoundry.workflow.lease", "0s"),
                Map.of("jfoundry.workflow.lease", "-5s"),
                Map.of("jfoundry.workflow.worker.capacity", "0"),
                Map.of("jfoundry.workflow.worker.interval", "0ms"),
                Map.of("jfoundry.workflow.worker.interval", "PT0.0000005S"));

        for (Map<String, String> values : invalidCases) {
            var config = build(values).getConfigMapping(QuarkusWorkflowConfig.class);
            assertThatThrownBy(() -> QuarkusWorkflowConfig.validate(config))
                    .as("Expected validation failure for %s", values)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    private static SmallRyeConfig build(Map<String, String> values) {
        return new SmallRyeConfigBuilder()
                .addDiscoveredConverters()
                .withSources(new PropertiesConfigSource(values, "test"))
                .withMapping(QuarkusWorkflowConfig.class)
                .build();
    }
}
