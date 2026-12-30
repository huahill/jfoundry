package io.huahill.jfoundry.quarkus.idempotency.jpa.deployment;

import io.huahill.jfoundry.infrastructure.idempotency.quarkus.QuarkusIdempotencyConfig;
import io.huahill.jfoundry.infrastructure.idempotency.quarkus.QuarkusJpaIdempotencyProducer;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.AdditionalIndexedClassesBuildItem;

/// Registers JPA command idempotency components and configuration mapping with Quarkus during augmentation.
class IdempotencyJpaProcessor {

    @BuildStep
    AdditionalBeanBuildItem registerIdempotencyProducer() {
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(QuarkusJpaIdempotencyProducer.class)
                .setUnremovable()
                .build();
    }

    @BuildStep
    AdditionalIndexedClassesBuildItem indexIdempotencyConfig() {
        return new AdditionalIndexedClassesBuildItem(QuarkusIdempotencyConfig.class.getName());
    }
}
