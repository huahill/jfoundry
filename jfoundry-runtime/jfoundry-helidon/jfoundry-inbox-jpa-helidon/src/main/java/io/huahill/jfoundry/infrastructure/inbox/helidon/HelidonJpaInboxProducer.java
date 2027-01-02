package io.huahill.jfoundry.infrastructure.inbox.helidon;

import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.helidon.HelidonSchemaConfig;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.Config;

/// Provides JPA-backed Inbox components for Helidon applications.
@Dependent
public final class HelidonJpaInboxProducer {

    static final String PREFIX = "jfoundry.inbox.";
    static final String REMOVED_TABLE_PREFIX_KEY = "jfoundry.inbox.table-prefix";
    static final String REMOVED_TABLE_NAME_KEY = "jfoundry.inbox.table-name";

    @Produces
    JdbcInboxMessageStore inboxMessageStore(EntityManager entityManager, Config config) {
        return new JdbcInboxMessageStore(
                new JpaConnectionAccess(() -> (EntityManager) entityManager.getDelegate()),
                resolveTablePrefix(config));
    }

    @Produces
    InboxTemplate inboxTemplate(InboxMessageStore store, TransactionRunner transactionRunner) {
        return new InboxTemplate(store, transactionRunner);
    }

    static String resolveTablePrefix(Config config) {
        for (String name : config.getPropertyNames()) {
            if (REMOVED_TABLE_PREFIX_KEY.equals(name) || REMOVED_TABLE_NAME_KEY.equals(name)) {
                throw new IllegalArgumentException(
                        name + " has been removed; configure jfoundry.schema.table-prefix instead");
            }
            if (name.startsWith(PREFIX)) {
                throw new IllegalArgumentException("Unknown inbox configuration property: " + name);
            }
        }
        return HelidonSchemaConfig.from(config).tablePrefix();
    }
}
