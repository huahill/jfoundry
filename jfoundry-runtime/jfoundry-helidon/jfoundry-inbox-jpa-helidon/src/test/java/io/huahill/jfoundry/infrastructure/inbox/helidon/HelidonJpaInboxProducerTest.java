package io.huahill.jfoundry.infrastructure.inbox.helidon;

import jakarta.enterprise.context.Dependent;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HelidonJpaInboxProducerTest {

    @Test
    void usesDependentScopeForNativeCdiCompatibility() {
        assertThat(HelidonJpaInboxProducer.class.isAnnotationPresent(Dependent.class)).isTrue();
    }
}
