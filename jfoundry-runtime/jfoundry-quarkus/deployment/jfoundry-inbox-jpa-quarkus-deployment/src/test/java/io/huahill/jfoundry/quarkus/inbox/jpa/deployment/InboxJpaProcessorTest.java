package io.huahill.jfoundry.quarkus.inbox.jpa.deployment;

import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.huahill.jfoundry.infrastructure.inbox.quarkus.QuarkusJpaInboxProducer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InboxJpaProcessorTest {
    @Test
    void registersTheInboxJdbcStoreProducer() {
        InboxJpaProcessor processor = new InboxJpaProcessor();
        AdditionalBeanBuildItem beans = processor.registerInboxProducer();
        assertThat(beans.getBeanClasses()).contains(QuarkusJpaInboxProducer.class.getName());
        assertThat(beans.isRemovable()).isFalse();
    }
}
