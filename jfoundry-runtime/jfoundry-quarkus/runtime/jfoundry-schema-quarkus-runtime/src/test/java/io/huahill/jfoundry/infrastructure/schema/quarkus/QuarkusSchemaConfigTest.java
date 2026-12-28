package io.huahill.jfoundry.infrastructure.schema.quarkus;

import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaCapabilities;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.smallrye.config.ConfigValidationException;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuarkusSchemaConfigTest {

    @Test
    void bindsDefaultsAndTighteningCapabilityOverrides() {
        var defaults = build(Map.of()).getConfigMapping(QuarkusSchemaConfig.class);
        SchemaPolicy defaultPolicy = QuarkusSchemaConfig.toPolicy(defaults);
        assertThat(defaultPolicy.mode()).isEqualTo(MigrationMode.MANUAL);
        assertThat(defaultPolicy.failOnRecommended()).isFalse();
        assertThat(defaults.tablePrefix()).isEqualTo("jfoundry_");
        assertThat(defaults.lockTimeout()).isEqualTo(Duration.ofSeconds(30));

        var custom = build(Map.of(
                "jfoundry.schema.migration.mode", "AUTO",
                "jfoundry.schema.validation.fail-on-recommended", "false",
                "jfoundry.schema.capabilities.workflow.migration.mode", "MANUAL",
                "jfoundry.schema.capabilities.workflow.validation.fail-on-recommended", "true"
        )).getConfigMapping(QuarkusSchemaConfig.class);
        SchemaPolicy policy = QuarkusSchemaConfig.toPolicy(custom);
        assertThat(policy.forCapability(SchemaCapabilities.WORKFLOW))
                .isEqualTo(new SchemaPolicy.EffectivePolicy(MigrationMode.MANUAL, true));
        assertThat(policy.forCapability(SchemaCapabilities.OUTBOX))
                .isEqualTo(new SchemaPolicy.EffectivePolicy(MigrationMode.AUTO, false));
    }

    @Test
    void rejectsUnknownKeysInvalidModesAndWideningOverrides() {
        assertThatThrownBy(() -> build(Map.of("jfoundry.schema.unknown", "true")))
                .isInstanceOf(ConfigValidationException.class);

        var badMode = build(Map.of("jfoundry.schema.migration.mode", "VALIDATE"))
                .getConfigMapping(QuarkusSchemaConfig.class);
        assertThatIllegalArgumentException().isThrownBy(() -> QuarkusSchemaConfig.toPolicy(badMode));

        var widened = build(Map.of(
                "jfoundry.schema.migration.mode", "MANUAL",
                "jfoundry.schema.capabilities.workflow.migration.mode", "AUTO"
        )).getConfigMapping(QuarkusSchemaConfig.class);
        assertThatIllegalArgumentException().isThrownBy(() -> QuarkusSchemaConfig.toPolicy(widened));
    }

    private static SmallRyeConfig build(Map<String, String> values) {
        return new SmallRyeConfigBuilder()
                .addDiscoveredConverters()
                .withSources(new PropertiesConfigSource(values, "test"))
                .withMapping(QuarkusSchemaConfig.class)
                .build();
    }
}
