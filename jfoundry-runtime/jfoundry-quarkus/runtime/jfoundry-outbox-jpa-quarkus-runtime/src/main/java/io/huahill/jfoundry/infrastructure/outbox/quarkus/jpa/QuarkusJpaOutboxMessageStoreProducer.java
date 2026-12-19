package io.huahill.jfoundry.infrastructure.outbox.quarkus.jpa;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;

/// Provides the default JPA-backed Outbox store for Quarkus applications.
@ApplicationScoped
public final class QuarkusJpaOutboxMessageStoreProducer {

    @Produces
    @DefaultBean
    OutboxMessageStore outboxMessageStore(EntityManager entityManager) {
        return new JdbcOutboxMessageStore(new JpaConnectionAccess(entityManager));
    }
}
