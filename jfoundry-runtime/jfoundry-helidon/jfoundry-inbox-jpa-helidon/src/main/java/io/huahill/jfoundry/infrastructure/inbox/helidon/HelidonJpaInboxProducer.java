package io.huahill.jfoundry.infrastructure.inbox.helidon;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.transaction.TransactionRunner;


/// Provides JPA-backed Inbox components for Helidon applications.
@Dependent
public final class HelidonJpaInboxProducer {

    @Produces
    InboxMessageStore inboxMessageStore(EntityManager entityManager) {
        return new JdbcInboxMessageStore(new JpaConnectionAccess(() -> (EntityManager) entityManager.getDelegate()));
    }

    @Produces
    InboxTemplate inboxTemplate(InboxMessageStore store, TransactionRunner transactionRunner) {
        return new InboxTemplate(store, transactionRunner);
    }
}
