package io.huahill.jfoundry.infrastructure.outbox.helidon.jpa;

import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.helidon.HelidonSchemaConfig;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.Config;

/// Provides the JPA-backed Outbox store for Helidon applications.
@Dependent
public final class HelidonJpaOutboxMessageStoreProducer {

    static final String REMOVED_TABLE_PREFIX_KEY = "jfoundry.outbox.table-prefix";
    static final String REMOVED_TABLE_NAME_KEY = "jfoundry.outbox.table-name";

    @Produces
    JdbcOutboxMessageStore outboxMessageStore(EntityManager entityManager, Config config) {
        return new JdbcOutboxMessageStore(
                new JpaConnectionAccess(() -> (EntityManager) entityManager.getDelegate()),
                resolveTablePrefix(config));
    }

    static String resolveTablePrefix(Config config) {
        if (config.getOptionalValue(REMOVED_TABLE_NAME_KEY, String.class).isPresent()) {
            throw new IllegalArgumentException(
                    REMOVED_TABLE_NAME_KEY + " has been removed; configure jfoundry.schema.table-prefix instead");
        }
        if (config.getOptionalValue(REMOVED_TABLE_PREFIX_KEY, String.class).isPresent()) {
            throw new IllegalArgumentException(
                    REMOVED_TABLE_PREFIX_KEY + " has been removed; configure jfoundry.schema.table-prefix instead");
        }
        return HelidonSchemaConfig.from(config).tablePrefix();
    }
}
