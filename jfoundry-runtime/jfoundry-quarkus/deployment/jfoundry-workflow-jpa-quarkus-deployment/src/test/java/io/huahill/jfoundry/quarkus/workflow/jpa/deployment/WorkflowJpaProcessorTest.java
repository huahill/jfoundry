package io.huahill.jfoundry.quarkus.workflow.jpa.deployment;

import io.huahill.jfoundry.infrastructure.workflow.quarkus.QuarkusJpaWorkflowProducer;
import io.huahill.jfoundry.infrastructure.workflow.quarkus.QuarkusWorkflowConfig;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.builditem.AdditionalIndexedClassesBuildItem;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowJpaProcessorTest {

    @Test
    void registersTheWorkflowProducerAndConfigMapping() {
        WorkflowJpaProcessor processor = new WorkflowJpaProcessor();
        AdditionalBeanBuildItem beans = processor.registerProducer();
        assertThat(beans.getBeanClasses()).contains(QuarkusJpaWorkflowProducer.class.getName());
        assertThat(beans.isRemovable()).isFalse();

        AdditionalIndexedClassesBuildItem indexed = processor.indexWorkflowConfig();
        assertThat(indexed.getClassesToIndex())
                .contains(QuarkusWorkflowConfig.class.getName(), QuarkusWorkflowConfig.Worker.class.getName());
    }
}
