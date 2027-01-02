package io.huahill.jfoundry.infrastructure.idempotency.quarkus;

import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.application.idempotency.IdempotencyPayloadSerializer;
import io.huahill.jfoundry.application.idempotency.IdempotencyStore;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.idempotency.jdbc.JdbcIdempotencyStore;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaConfig;
import io.quarkus.arc.DefaultBean;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.Objects;

/// Provides default JPA-backed command idempotency components for Quarkus applications.
@ApplicationScoped
public final class QuarkusJpaIdempotencyProducer {

    @Produces
    @DefaultBean
    @Singleton
    JdbcIdempotencyStore idempotencyStore(EntityManager entityManager,
                                          QuarkusIdempotencyConfig config,
                                          QuarkusSchemaConfig schemaConfig) {
        QuarkusIdempotencyConfig.validate(config);
        return new JdbcIdempotencyStore(
                new JpaConnectionAccess(entityManager),
                TablePrefix.validate(schemaConfig.tablePrefix()));
    }

    @Produces
    @DefaultBean
    @Singleton
    IdempotencyPayloadSerializer idempotencyPayloadSerializer(Instance<ObjectMapper> objectMappers) {
        ObjectMapper mapper = objectMappers.isResolvable() ? objectMappers.get() : new ObjectMapper();
        return new JacksonIdempotencyPayloadSerializer(mapper);
    }

    @Produces
    @DefaultBean
    @Singleton
    IdempotencyExecutor idempotencyExecutor(IdempotencyStore store,
                                            TransactionRunner transactions,
                                            IdempotencyPayloadSerializer serializer,
                                            Instance<Clock> clocks,
                                            QuarkusIdempotencyConfig config) {
        QuarkusIdempotencyConfig.validate(config);
        Clock clock = clocks.isResolvable() ? clocks.get() : Clock.systemUTC();
        return new IdempotencyExecutor(
                store,
                transactions,
                serializer,
                clock,
                config.defaultLease(),
                config.defaultRetention());
    }

    void validateOnStartup(@Observes StartupEvent event,
                           QuarkusIdempotencyConfig config) {
        QuarkusIdempotencyConfig.validate(config);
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
