package io.huahill.jfoundry.helidon.integration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import io.huahill.jfoundry.application.transaction.TransactionRunner;

/// CDI test bean that proves a Helidon transaction commits to the configured database.
@ApplicationScoped
public class TransactionPersistenceVerifier {

    private final TransactionRunner transactionRunner;

    @jakarta.enterprise.inject.Produces
    static io.huahill.jfoundry.application.workflow.Handlers handlers() {
        var registry = new io.huahill.jfoundry.application.workflow.Handlers();
        registry.register("save", c -> io.huahill.jfoundry.application.workflow.TaskResult.success());
        return registry;
    }

    @PersistenceContext
    EntityManager entityManager;

    @jakarta.enterprise.inject.Produces
    EntityManager currentEntityManager() {
        return entityManager;
    }

    @Inject
    TransactionPersistenceVerifier(TransactionRunner transactionRunner) {
        this.transactionRunner = transactionRunner;
    }

    int persistAndCount() {
        transactionRunner.run(() -> entityManager.persist(new TransactionVerificationRecord()));
        return transactionRunner.call(() -> entityManager.createQuery(
                        "select count(record) from TransactionVerificationRecord record", Long.class)
                .getSingleResult()
                .intValue());
    }
}
