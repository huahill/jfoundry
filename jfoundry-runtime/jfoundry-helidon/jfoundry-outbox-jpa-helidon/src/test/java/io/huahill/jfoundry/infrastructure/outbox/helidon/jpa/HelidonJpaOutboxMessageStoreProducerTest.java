package io.huahill.jfoundry.infrastructure.outbox.helidon.jpa;

import jakarta.enterprise.context.Dependent;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.infrastructure.outbox.jpa.JpaOutboxMessageStore;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.assertj.core.api.Assertions.assertThat;

class HelidonJpaOutboxMessageStoreProducerTest {

    @Test
    void usesDependentScopeForNativeCdiCompatibility() {
        assertThat(HelidonJpaOutboxMessageStoreProducer.class.isAnnotationPresent(Dependent.class)).isTrue();
    }


    @Test
    void createsTheExistingJpaOutboxStore() {
        // The producer only wires dependencies; no persistence call is made until the store is used.
        EntityManager unusedEntityManager = (EntityManager) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{EntityManager.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
        OutboxMessageStore store =
                new HelidonJpaOutboxMessageStoreProducer().outboxMessageStore(unusedEntityManager);

        assertThat(store).isInstanceOf(JpaOutboxMessageStore.class);
    }
}
