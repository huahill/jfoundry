package io.huahill.jfoundry.infrastructure.outbox.helidon.jpa;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;

/// Provides the JPA-backed Outbox store for Helidon applications.
@Dependent
public final class HelidonJpaOutboxMessageStoreProducer {

    @Produces
    OutboxMessageStore outboxMessageStore(EntityManager entityManager) {
        return new JdbcOutboxMessageStore(new JpaConnectionAccess(() -> (EntityManager) entityManager.getDelegate()));
    }
}
