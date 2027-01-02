package io.huahill.jfoundry.infrastructure.inbox.quarkus;

import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaConfig;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.Config;

/// Provides default JPA Inbox components for Quarkus applications.
@ApplicationScoped
public final class QuarkusJpaInboxProducer {

    static final String PREFIX = "jfoundry.inbox.";
    static final String REMOVED_TABLE_PREFIX_KEY = "jfoundry.inbox.table-prefix";
    static final String REMOVED_TABLE_NAME_KEY = "jfoundry.inbox.table-name";

    @Produces
    @DefaultBean
    JdbcInboxMessageStore inboxMessageStore(EntityManager entityManager,
                                            QuarkusSchemaConfig schemaConfig,
                                            Config config) {
        rejectRemovedAndUnknownProperties(config);
        return new JdbcInboxMessageStore(
                new JpaConnectionAccess(entityManager),
                TablePrefix.validate(schemaConfig.tablePrefix()));
    }

    @Produces
    @DefaultBean
    InboxTemplate inboxTemplate(InboxMessageStore store, TransactionRunner transactionRunner) {
        return new InboxTemplate(store, transactionRunner);
    }

    static void rejectRemovedAndUnknownProperties(Config config) {
        for (String name : config.getPropertyNames()) {
            if (REMOVED_TABLE_PREFIX_KEY.equals(name) || REMOVED_TABLE_NAME_KEY.equals(name)) {
                throw new IllegalArgumentException(
                        name + " has been removed; configure jfoundry.schema.table-prefix instead");
            }
            if (name.startsWith(PREFIX)) {
                throw new IllegalArgumentException("Unknown inbox configuration property: " + name);
            }
        }
    }
}
