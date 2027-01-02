package io.huahill.jfoundry.infrastructure.inbox.helidon;

import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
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

class HelidonJpaInboxProducerTest {

    @Test
    void usesDependentScopeForNativeCdiCompatibility() {
        assertThat(HelidonJpaInboxProducer.class.isAnnotationPresent(Dependent.class)).isTrue();
    }

    @Test
    void createsInboxStoreWithDefaultAndCustomTablePrefix() {
        EntityManager unusedEntityManager = (EntityManager) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{EntityManager.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
        var producer = new HelidonJpaInboxProducer();

        var defaultStore = (JdbcInboxMessageStore) producer.inboxMessageStore(unusedEntityManager, mapConfig(Map.of()));
        assertThat(defaultStore.tableName()).isEqualTo("jfoundry_inbox_message");

        var customStore = (JdbcInboxMessageStore) producer.inboxMessageStore(
                unusedEntityManager, mapConfig(Map.of("jfoundry.schema.table-prefix", "ci_")));
        assertThat(customStore.tableName()).isEqualTo("ci_inbox_message");

        assertThatIllegalArgumentException().isThrownBy(() -> producer.inboxMessageStore(
                unusedEntityManager, mapConfig(Map.of("jfoundry.inbox.table-name", "legacy_inbox"))));
        assertThatIllegalArgumentException().isThrownBy(() -> producer.inboxMessageStore(
                unusedEntityManager, mapConfig(Map.of("jfoundry.inbox.table-prefix", "ci_"))));
        assertThatIllegalArgumentException().isThrownBy(() -> producer.inboxMessageStore(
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
