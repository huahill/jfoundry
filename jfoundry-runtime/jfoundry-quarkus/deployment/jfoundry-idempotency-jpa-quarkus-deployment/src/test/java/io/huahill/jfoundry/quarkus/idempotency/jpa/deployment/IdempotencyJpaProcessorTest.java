package io.huahill.jfoundry.quarkus.idempotency.jpa.deployment;

import io.huahill.jfoundry.infrastructure.idempotency.quarkus.QuarkusIdempotencyConfig;
import io.huahill.jfoundry.infrastructure.idempotency.quarkus.QuarkusJpaIdempotencyProducer;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.builditem.AdditionalIndexedClassesBuildItem;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyJpaProcessorTest {

    @Test
    void registersTheIdempotencyProducerAndConfigMapping() {
        IdempotencyJpaProcessor processor = new IdempotencyJpaProcessor();
        AdditionalBeanBuildItem beans = processor.registerIdempotencyProducer();
        assertThat(beans.getBeanClasses()).contains(QuarkusJpaIdempotencyProducer.class.getName());
        assertThat(beans.isRemovable()).isFalse();

        AdditionalIndexedClassesBuildItem indexed = processor.indexIdempotencyConfig();
        assertThat(indexed.getClassesToIndex()).contains(QuarkusIdempotencyConfig.class.getName());
    }
}
