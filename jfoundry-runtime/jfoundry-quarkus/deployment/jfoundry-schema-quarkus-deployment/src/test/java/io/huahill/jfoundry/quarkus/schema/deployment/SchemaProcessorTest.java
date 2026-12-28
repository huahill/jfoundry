package io.huahill.jfoundry.quarkus.schema.deployment;

import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaConfig;
import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaInitializer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SchemaProcessorTest {

    @Test
    void registersInitializerConfigMappingAndNativeSqlResources() {
        var processor = new SchemaProcessor();
        assertThat(processor.registerSchemaInitializer().getBeanClasses())
                .containsExactly(QuarkusSchemaInitializer.class.getName());
        assertThat(processor.indexSchemaConfig().getClassesToIndex())
                .containsExactly(QuarkusSchemaConfig.class.getName());
        assertThat(processor.registerSqlResources().getIncludeGlobs())
                .contains("jfoundry/sql/**/*.sql");
    }
}
