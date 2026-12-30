package io.huahill.jfoundry.infrastructure.inbox.quarkus;

import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.Config;

/// Provides default JPA Inbox components for Quarkus applications.
@ApplicationScoped
public final class QuarkusJpaInboxProducer {

    static final String PREFIX = "jfoundry.inbox.";
    static final String TABLE_PREFIX_KEY = "jfoundry.inbox.table-prefix";

    @Produces
    @DefaultBean
    JdbcInboxMessageStore inboxMessageStore(EntityManager entityManager, Config config) {
        return new JdbcInboxMessageStore(new JpaConnectionAccess(entityManager), resolveTablePrefix(config));
    }

    @Produces
    @DefaultBean
    InboxTemplate inboxTemplate(InboxMessageStore store, TransactionRunner transactionRunner) {
        return new InboxTemplate(store, transactionRunner);
    }

    static String resolveTablePrefix(Config config) {
        for (String name : config.getPropertyNames()) {
            if (name.startsWith(PREFIX) && !TABLE_PREFIX_KEY.equals(name)) {
                throw new IllegalArgumentException("Unknown inbox configuration property: " + name);
            }
        }
        String prefix = config.getOptionalValue(TABLE_PREFIX_KEY, String.class).orElse(TablePrefix.DEFAULT);
        return TablePrefix.validate(prefix);
    }
}
