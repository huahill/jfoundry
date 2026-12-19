package io.huahill.jfoundry.quarkus.outbox.jpa.deployment;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.huahill.jfoundry.infrastructure.outbox.quarkus.jpa.QuarkusJpaOutboxMessageStoreProducer;


/// Registers the JPA Outbox store with Quarkus during augmentation.
class OutboxJpaProcessor {


    @BuildStep
    AdditionalBeanBuildItem registerOutboxMessageStoreProducer() {
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(QuarkusJpaOutboxMessageStoreProducer.class)
                .setUnremovable()
                .build();
    }
}
