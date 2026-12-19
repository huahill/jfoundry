package io.huahill.jfoundry.quarkus.workflow.jpa.deployment;

import io.huahill.jfoundry.infrastructure.workflow.quarkus.QuarkusJpaWorkflowProducer;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;

class WorkflowJpaProcessor {
    @BuildStep
    AdditionalBeanBuildItem registerProducer() {
        return AdditionalBeanBuildItem.builder().addBeanClass(QuarkusJpaWorkflowProducer.class)
                .setUnremovable().build();
    }
}
