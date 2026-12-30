package io.huahill.jfoundry.quarkus.schema.deployment;

import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaConfig;
import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaInitializer;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.AdditionalIndexedClassesBuildItem;
import io.quarkus.deployment.builditem.nativeimage.NativeImageResourcePatternsBuildItem;

/// Registers JFoundry schema startup verification, config mapping, and framework SQL resources for Native Image.
class SchemaProcessor {

    @BuildStep
    AdditionalBeanBuildItem registerSchemaInitializer() {
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(QuarkusSchemaInitializer.class)
                .setUnremovable()
                .build();
    }

    @BuildStep
    AdditionalIndexedClassesBuildItem indexSchemaConfig() {
        return new AdditionalIndexedClassesBuildItem(QuarkusSchemaConfig.class.getName());
    }

    @BuildStep
    NativeImageResourcePatternsBuildItem registerSqlResources() {
        return NativeImageResourcePatternsBuildItem.builder()
                .includeGlob("jfoundry/sql/**/*.sql")
                .build();
    }
}
