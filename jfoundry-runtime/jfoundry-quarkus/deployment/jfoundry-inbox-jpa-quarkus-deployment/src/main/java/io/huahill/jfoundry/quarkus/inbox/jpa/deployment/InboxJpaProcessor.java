package io.huahill.jfoundry.quarkus.inbox.jpa.deployment;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.huahill.jfoundry.infrastructure.inbox.quarkus.QuarkusJpaInboxProducer;


/// Registers JPA Inbox components with Quarkus during augmentation.
class InboxJpaProcessor {


    @BuildStep
    AdditionalBeanBuildItem registerInboxProducer() {
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(QuarkusJpaInboxProducer.class)
                .setUnremovable()
                .build();
    }
}
