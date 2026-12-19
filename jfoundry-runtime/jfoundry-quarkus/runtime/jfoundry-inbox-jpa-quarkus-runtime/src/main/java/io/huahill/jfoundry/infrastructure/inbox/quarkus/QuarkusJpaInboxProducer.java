package io.huahill.jfoundry.infrastructure.inbox.quarkus;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.transaction.TransactionRunner;


/// Provides default JPA Inbox components for Quarkus applications.
@ApplicationScoped
public final class QuarkusJpaInboxProducer {

    @Produces
    @DefaultBean
    InboxMessageStore inboxMessageStore(EntityManager entityManager) {
        return new JdbcInboxMessageStore(new JpaConnectionAccess(entityManager));
    }

    @Produces
    @DefaultBean
    InboxTemplate inboxTemplate(InboxMessageStore store, TransactionRunner transactionRunner) {
        return new InboxTemplate(store, transactionRunner);
    }
}
