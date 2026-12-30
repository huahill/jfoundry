package io.huahill.jfoundry.quarkus.workflow.jpa.deployment;

import io.huahill.jfoundry.infrastructure.workflow.quarkus.QuarkusJpaWorkflowProducer;
import io.huahill.jfoundry.infrastructure.workflow.quarkus.QuarkusWorkflowConfig;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.AdditionalIndexedClassesBuildItem;

class WorkflowJpaProcessor {

    @BuildStep
    AdditionalBeanBuildItem registerProducer() {
        return AdditionalBeanBuildItem.builder()
                .addBeanClass(QuarkusJpaWorkflowProducer.class)
                .setUnremovable()
                .build();
    }

    @BuildStep
    AdditionalIndexedClassesBuildItem indexWorkflowConfig() {
        return new AdditionalIndexedClassesBuildItem(
                QuarkusWorkflowConfig.class.getName(),
                QuarkusWorkflowConfig.Worker.class.getName());
    }
}
