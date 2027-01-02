package io.huahill.jfoundry.infrastructure.outbox.helidon.jpa;

import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import jakarta.enterprise.context.Dependent;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.ConfigValue;
import org.eclipse.microprofile.config.spi.ConfigSource;
import org.eclipse.microprofile.config.spi.Converter;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class HelidonJpaOutboxMessageStoreProducerTest {

    @Test
    void usesDependentScopeForNativeCdiCompatibility() {
        assertThat(HelidonJpaOutboxMessageStoreProducer.class.isAnnotationPresent(Dependent.class)).isTrue();
    }

    @Test
    void createsTheJdbcOutboxStoreWithDefaultAndCustomTablePrefix() {
        EntityManager unusedEntityManager = (EntityManager) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{EntityManager.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
        var producer = new HelidonJpaOutboxMessageStoreProducer();

        OutboxMessageStore defaultStore = producer.outboxMessageStore(unusedEntityManager, mapConfig(Map.of()));
        assertThat(defaultStore).isInstanceOf(JdbcOutboxMessageStore.class);
        assertThat(((JdbcOutboxMessageStore) defaultStore).tableName()).isEqualTo("jfoundry_outbox_message");

        OutboxMessageStore customStore = producer.outboxMessageStore(
                unusedEntityManager, mapConfig(Map.of("jfoundry.schema.table-prefix", "ci_")));
        assertThat(((JdbcOutboxMessageStore) customStore).tableName()).isEqualTo("ci_outbox_message");

        assertThatIllegalArgumentException().isThrownBy(() -> producer.outboxMessageStore(
                unusedEntityManager, mapConfig(Map.of("jfoundry.outbox.table-name", "legacy_outbox"))));
        assertThatIllegalArgumentException().isThrownBy(() -> producer.outboxMessageStore(
                unusedEntityManager, mapConfig(Map.of("jfoundry.outbox.table-prefix", "ci_"))));
        assertThatIllegalArgumentException().isThrownBy(() -> producer.outboxMessageStore(
                unusedEntityManager, mapConfig(Map.of("jfoundry.schema.table-prefix", "bad-prefix"))));
    }

    private static Config mapConfig(Map<String, String> values) {
        return new Config() {
            @Override
            public <T> T getValue(String propertyName, Class<T> propertyType) {
                return getOptionalValue(propertyName, propertyType).orElseThrow();
            }

            @Override
            public ConfigValue getConfigValue(String propertyName) {
                throw new UnsupportedOperationException();
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> Optional<T> getOptionalValue(String propertyName, Class<T> propertyType) {
                String raw = values.get(propertyName);
                return raw == null ? Optional.empty() : Optional.of((T) raw);
            }

            @Override
            public Iterable<String> getPropertyNames() {
                return values.keySet();
            }

            @Override
            public Iterable<ConfigSource> getConfigSources() {
                return List.of();
            }

            @Override
            public <T> Optional<Converter<T>> getConverter(Class<T> forType) {
                return Optional.empty();
            }

            @Override
            public <T> T unwrap(Class<T> type) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
