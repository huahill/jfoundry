package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.application.idempotency.IdempotencyPayloadSerializer;
import io.huahill.jfoundry.application.idempotency.IdempotencyStore;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.autoconfigure.transaction.TransactionRunnerAutoConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.util.Objects;

/// Auto-configures {@link IdempotencyExecutor} and an optional Jackson 3 JSON result-summary serializer.
@AutoConfiguration(
        after = {IdempotencyJdbcAutoConfiguration.class, TransactionRunnerAutoConfiguration.class},
        afterName = "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration")
@ConditionalOnClass(IdempotencyExecutor.class)
@EnableConfigurationProperties(IdempotencyProperties.class)
public class IdempotencyAutoConfiguration {

    @Bean
    @ConditionalOnBean({IdempotencyStore.class, TransactionRunner.class})
    @ConditionalOnMissingBean(IdempotencyExecutor.class)
    public IdempotencyExecutor idempotencyExecutor(IdempotencyStore store,
                                                   TransactionRunner transactions,
                                                   IdempotencyProperties properties,
                                                   ObjectProvider<IdempotencyPayloadSerializer> serializer,
                                                   ObjectProvider<Clock> clock) {
        return new IdempotencyExecutor(
                store,
                transactions,
                serializer.getIfAvailable(),
                clock.getIfUnique(Clock::systemUTC),
                properties.getDefaultLease(),
                properties.getDefaultRetention());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(ObjectMapper.class)
    static class JacksonSerializerConfiguration {

        @Bean
        @ConditionalOnBean(ObjectMapper.class)
        @ConditionalOnMissingBean(IdempotencyPayloadSerializer.class)
        IdempotencyPayloadSerializer jacksonIdempotencyPayloadSerializer(ObjectMapper objectMapper) {
            return new JacksonIdempotencyPayloadSerializer(objectMapper);
        }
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
