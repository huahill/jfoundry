package io.huahill.jfoundry.infrastructure.idempotency.helidon;

import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.application.idempotency.IdempotencyPayloadSerializer;
import io.huahill.jfoundry.application.idempotency.IdempotencyStore;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.idempotency.jdbc.JdbcIdempotencyStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.helidon.HelidonSchemaConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.eclipse.microprofile.config.Config;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.Objects;

/// Provides JPA-backed command idempotency components for Helidon MP applications.
@Dependent
public class HelidonJpaIdempotencyProducer {

    @PersistenceContext
    EntityManager manager;

    @Produces
    @Singleton
    JdbcIdempotencyStore idempotencyStore(Config config) {
        HelidonIdempotencyConfig.from(config);
        String tablePrefix = HelidonSchemaConfig.from(config).tablePrefix();
        // The Helidon JTA wrapper does not implement the JPA 3.2 connection callback.
        return new JdbcIdempotencyStore(
                new JpaConnectionAccess(() -> (EntityManager) manager.getDelegate()),
                tablePrefix);
    }

    @Produces
    @Singleton
    IdempotencyPayloadSerializer idempotencyPayloadSerializer(Instance<ObjectMapper> objectMappers) {
        ObjectMapper mapper = objectMappers.isResolvable() ? objectMappers.get() : new ObjectMapper();
        return new JacksonIdempotencyPayloadSerializer(mapper);
    }

    @Produces
    @Singleton
    IdempotencyExecutor idempotencyExecutor(IdempotencyStore store,
                                            TransactionRunner transactions,
                                            Instance<IdempotencyPayloadSerializer> serializers,
                                            Instance<Clock> clocks,
                                            Config config) {
        var settings = HelidonIdempotencyConfig.from(config);
        IdempotencyPayloadSerializer serializer = serializers.isResolvable()
                ? serializers.get()
                : new JacksonIdempotencyPayloadSerializer(new ObjectMapper());
        Clock clock = clocks.isResolvable() ? clocks.get() : Clock.systemUTC();
        return new IdempotencyExecutor(
                store,
                transactions,
                serializer,
                clock,
                settings.defaultLease(),
                settings.defaultRetention());
    }

    void validateOnStartup(@Observes @Initialized(ApplicationScoped.class) Object event, Config config) {
        HelidonIdempotencyConfig.from(config);
    }

    /// Lightweight Jackson 3 JSON serializer for idempotency result summaries without Java native serialization.
    static final class JacksonIdempotencyPayloadSerializer implements IdempotencyPayloadSerializer {

        private final ObjectMapper objectMapper;

        JacksonIdempotencyPayloadSerializer(ObjectMapper objectMapper) {
            this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
        }

        @Override
        public String serialize(Object value) {
            try {
                return objectMapper.writeValueAsString(Objects.requireNonNull(value, "value must not be null"));
            } catch (JacksonException failure) {
                throw new IllegalStateException(
                        "Failed to serialize idempotency result summary: " + value.getClass().getName(), failure);
            }
        }

        @Override
        public <T> T deserialize(String payload, Class<T> targetType) {
            try {
                return objectMapper.readValue(
                        Objects.requireNonNull(payload, "payload must not be null"),
                        Objects.requireNonNull(targetType, "targetType must not be null"));
            } catch (JacksonException failure) {
                throw new IllegalStateException(
                        "Failed to deserialize idempotency result summary as " + targetType.getName(), failure);
            }
        }
    }
}
