package io.huahill.jfoundry.infrastructure.inbox.quarkus;

import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.inbox.jpa.JpaInboxClaimStrategies;
import io.huahill.jfoundry.infrastructure.inbox.jpa.JpaInboxClaimStrategy;
import io.huahill.jfoundry.infrastructure.inbox.jpa.JpaInboxMessageStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaEntityAccess;

import javax.sql.DataSource;
import java.sql.SQLException;

/// Provides default JPA Inbox components for Quarkus applications.
@ApplicationScoped
public final class QuarkusJpaInboxProducer {

    @Produces
    @DefaultBean
    JpaInboxClaimStrategy claimStrategy(DataSource dataSource) {
        try (var connection = dataSource.getConnection()) {
            return JpaInboxClaimStrategies.forProductName(connection.getMetaData().getDatabaseProductName());
        } catch (SQLException exception) {
            throw new IllegalStateException("Unable to determine database product for JpaInboxClaimStrategy", exception);
        }
    }

    @Produces
    @DefaultBean
    InboxMessageStore inboxMessageStore(EntityManager entityManager, JpaEntityAccess entityAccess,
                                        JpaInboxClaimStrategy claimStrategy) {
        return new JpaInboxMessageStore(entityManager, entityAccess, claimStrategy);
    }

    @Produces
    @DefaultBean
    InboxTemplate inboxTemplate(InboxMessageStore store, TransactionRunner transactionRunner) {
        return new InboxTemplate(store, transactionRunner);
    }
}
