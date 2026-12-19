package io.huahill.jfoundry.quarkus.outbox.jpa.deployment;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.huahill.jfoundry.infrastructure.outbox.quarkus.jpa.QuarkusJpaOutboxMessageStoreProducer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;


class OutboxJpaProcessorTest {

    @Test
    void registersTheOutboxJdbcStoreStoreProducer() {
        OutboxJpaProcessor processor = new OutboxJpaProcessor();

        AdditionalBeanBuildItem beans = processor.registerOutboxMessageStoreProducer();

        assertThat(beans.getBeanClasses()).contains(QuarkusJpaOutboxMessageStoreProducer.class.getName());
        assertThat(beans.isRemovable()).isFalse();
    }
}
