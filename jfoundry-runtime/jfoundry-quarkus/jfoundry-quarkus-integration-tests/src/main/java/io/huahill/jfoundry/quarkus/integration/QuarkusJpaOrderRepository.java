package io.huahill.jfoundry.quarkus.integration;

import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaAggregateRepository;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaEntityAccess;

@Singleton
public class QuarkusJpaOrderRepository
        extends JpaAggregateRepository<QuarkusJpaOrder, QuarkusJpaOrderId, QuarkusJpaOrderEntity, String> {

    public QuarkusJpaOrderRepository(EntityManager entityManager, JpaEntityAccess entityAccess) {
        super(entityManager, entityAccess, QuarkusJpaOrderEntity.class, new QuarkusJpaOrderMapper());
    }
}
