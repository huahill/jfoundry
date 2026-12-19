package io.huahill.jfoundry.autoconfigure;

import tools.jackson.databind.ObjectMapper;
import io.huahill.jfoundry.application.messaging.PayloadSerializer;
import io.huahill.jfoundry.application.outbox.BackoffStrategy;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.application.outbox.OutboxTemplate;
import io.huahill.jfoundry.autoconfigure.outbox.OutboxTemplateAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxTemplateAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OutboxTemplateAutoConfiguration.class));

    @Test
    void createsTemplateWhenStoreAndSerializerExist() {
        runner.withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(OutboxMessageStore.class, StubOutboxMessageStore::new)
                .run(context -> assertThat(context).hasSingleBean(OutboxTemplate.class));
    }

    @Test
    void createsTemplateWithBootConfiguredObjectMapper() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        OutboxTemplateAutoConfiguration.class,
                        JacksonAutoConfiguration.class))
                .withBean(OutboxMessageStore.class, StubOutboxMessageStore::new)
                .run(context -> assertThat(context).hasSingleBean(OutboxTemplate.class));
    }

    @Test
    void backsOffWhenUserProvidesTemplate() {
        StubOutboxMessageStore store = new StubOutboxMessageStore();
        PayloadSerializer serializer = payload -> "{}";
        OutboxTemplate custom = new OutboxTemplate(store, serializer);

        runner.withBean(OutboxMessageStore.class, () -> store)
                .withBean(PayloadSerializer.class, () -> serializer)
                .withBean(OutboxTemplate.class, () -> custom)
                .run(context -> assertThat(context.getBean(OutboxTemplate.class)).isSameAs(custom));
    }

    @Test
    void doesNotCreateTemplateWithoutStore() {
        runner.withBean(ObjectMapper.class, ObjectMapper::new)
                .run(context -> assertThat(context).doesNotHaveBean(OutboxTemplate.class));
    }

    @Test
    void doesNotCreateTemplateWithoutSerializer() {
        runner.withBean(OutboxMessageStore.class, StubOutboxMessageStore::new)
                .run(context -> assertThat(context).doesNotHaveBean(OutboxTemplate.class));
    }

    private static final class StubOutboxMessageStore implements OutboxMessageStore {

        @Override
        public void append(OutboxMessage entry) {
        }

        @Override
        public java.util.List<io.huahill.jfoundry.application.outbox.OutboxDelivery> deliveries(
                java.util.Collection<String> eventIds) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void markAsPublished(String eventId, String claimToken) {
        }

        @Override
        public void markAsFailed(
                String eventId, String claimToken, String errorMessage, int maxRetries, BackoffStrategy backoff) {
        }

        @Override
        public void reactivate(String eventId) {
        }

        @Override
        public List<OutboxMessage> claimDispatchable(int limit, String claimerId) {
            return List.of();
        }

        @Override
        public int recoverStuckDispatching(Instant cutoff) {
            return 0;
        }

        @Override
        public int deleteByStatusAndOccurredAtBefore(
                OutboxMessageStatus status, Instant cutoff, int batchSize) {
            return 0;
        }
    }
}
