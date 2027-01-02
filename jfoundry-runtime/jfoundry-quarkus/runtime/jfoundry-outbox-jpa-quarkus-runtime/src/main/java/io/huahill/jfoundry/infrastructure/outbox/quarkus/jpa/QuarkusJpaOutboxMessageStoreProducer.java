package io.huahill.jfoundry.infrastructure.outbox.quarkus.jpa;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaConfig;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.Config;

/// Provides the default JPA-backed Outbox store for Quarkus applications.
@ApplicationScoped
public final class QuarkusJpaOutboxMessageStoreProducer {

    static final String REMOVED_TABLE_PREFIX_KEY = "jfoundry.outbox.table-prefix";
    static final String REMOVED_TABLE_NAME_KEY = "jfoundry.outbox.table-name";

    @Produces
    @DefaultBean
    JdbcOutboxMessageStore outboxMessageStore(EntityManager entityManager,
                                              QuarkusSchemaConfig schemaConfig,
                                              Config config) {
        rejectRemovedProperties(config);
        return new JdbcOutboxMessageStore(
                new JpaConnectionAccess(entityManager),
                TablePrefix.validate(schemaConfig.tablePrefix()));
    }

    static void rejectRemovedProperties(Config config) {
        if (config.getOptionalValue(REMOVED_TABLE_NAME_KEY, String.class).isPresent()) {
            throw new IllegalArgumentException(
                    REMOVED_TABLE_NAME_KEY + " has been removed; configure jfoundry.schema.table-prefix instead");
        }
        if (config.getOptionalValue(REMOVED_TABLE_PREFIX_KEY, String.class).isPresent()) {
            throw new IllegalArgumentException(
                    REMOVED_TABLE_PREFIX_KEY + " has been removed; configure jfoundry.schema.table-prefix instead");
        }
    }
}
