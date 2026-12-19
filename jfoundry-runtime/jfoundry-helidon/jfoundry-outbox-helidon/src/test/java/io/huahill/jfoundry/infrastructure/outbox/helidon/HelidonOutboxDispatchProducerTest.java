package io.huahill.jfoundry.infrastructure.outbox.helidon;

import jakarta.enterprise.inject.Instance;
import io.huahill.jfoundry.application.messaging.MessageSender;
import io.huahill.jfoundry.application.messaging.SendResult;
import io.huahill.jfoundry.application.outbox.BackoffStrategy;
import io.huahill.jfoundry.application.outbox.DefaultOutboxDispatchService;
import io.huahill.jfoundry.application.outbox.OutboxDispatcher;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import io.huahill.jfoundry.application.transaction.TransactionCallback;
import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class HelidonOutboxDispatchProducerTest {

    @Test
    void producedDispatcherDoesNotResolveDependenciesWhenMissing() {
        HelidonOutboxDispatchProducer producer = new HelidonOutboxDispatchProducer();
        OutboxDispatcher dispatcher = producer.outboxDispatcher(
                unavailableStore(),
                unavailableSender(),
                new NoOpTransactionRunner(),
                5,
                Duration.ofSeconds(1),
                Duration.ofMinutes(5));

        assertThatCode(() -> dispatcher.dispatch(11)).doesNotThrowAnyException();
        assertThat(dispatcher).isInstanceOf(DefaultOutboxDispatchService.class);
    }

    @Test
    void producedDispatcherDelegatesWithTheConfiguredBatchSize() {
        RecordingOutboxMessageStore store = new RecordingOutboxMessageStore();
        store.messages = List.of(message("evt-1"));
        RecordingTransactionRunner transactionRunner = new RecordingTransactionRunner();
        HelidonOutboxDispatchProducer producer = new HelidonOutboxDispatchProducer();
        OutboxDispatcher dispatcher = producer.outboxDispatcher(
                availableStore(store),
                availableSender(message -> SendResult.ok()),
                transactionRunner,
                5,
                Duration.ofSeconds(1),
                Duration.ofMinutes(5));

        assertThat(dispatcher).isInstanceOf(DefaultOutboxDispatchService.class);
        dispatcher.dispatch(37);

        assertThat(store.claimBatchSize).isEqualTo(37);
        assertThat(store.claimerId).isNotBlank();
        assertThat(store.published).containsExactly("evt-1");
        assertThat(transactionRunner.options).hasSize(2);
    }

    @Test
    void producedDispatcherValidatesBackoffWhenDependenciesAreAvailable() {
        HelidonOutboxDispatchProducer producer = new HelidonOutboxDispatchProducer();
        assertThatCode(() -> producer.outboxDispatcher(
                availableStore(new RecordingOutboxMessageStore()),
                availableSender(message -> SendResult.ok()),
                new NoOpTransactionRunner(),
                5,
                Duration.ZERO,
                Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("base must be positive");
    }

    @SuppressWarnings("unchecked")
    private static Instance<OutboxMessageStore> unavailableStore() {
        return (Instance<OutboxMessageStore>) Proxy.newProxyInstance(
                HelidonOutboxDispatchProducerTest.class.getClassLoader(),
                new Class<?>[]{Instance.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isResolvable" -> false;
                    case "isUnsatisfied" -> true;
                    default -> throwUnsupported(method.getName());
                });
    }

    @SuppressWarnings("unchecked")
    private static Instance<MessageSender> unavailableSender() {
        return (Instance<MessageSender>) Proxy.newProxyInstance(
                HelidonOutboxDispatchProducerTest.class.getClassLoader(),
                new Class<?>[]{Instance.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isResolvable" -> false;
                    case "isUnsatisfied" -> true;
                    default -> throwUnsupported(method.getName());
                });
    }

    @SuppressWarnings("unchecked")
    private static Instance<OutboxMessageStore> availableStore(OutboxMessageStore store) {
        return (Instance<OutboxMessageStore>) Proxy.newProxyInstance(
                HelidonOutboxDispatchProducerTest.class.getClassLoader(),
                new Class<?>[]{Instance.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isResolvable" -> true;
                    case "get" -> store;
                    default -> throwUnsupported(method.getName());
                });
    }

    @SuppressWarnings("unchecked")
    private static Instance<MessageSender> availableSender(MessageSender sender) {
        return (Instance<MessageSender>) Proxy.newProxyInstance(
                HelidonOutboxDispatchProducerTest.class.getClassLoader(),
                new Class<?>[]{Instance.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isResolvable" -> true;
                    case "get" -> sender;
                    default -> throwUnsupported(method.getName());
                });
    }

    private static Object throwUnsupported(String method) {
        throw new UnsupportedOperationException(method);
    }

    private static OutboxMessage message(String eventId) {
        return OutboxMessage.newPending(eventId, "topic", "key-" + eventId, "type", "{}", Instant.now());
    }

    private static final class NoOpTransactionRunner implements TransactionRunner {

        @Override
        public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
            return callback.execute();
        }
    }

    private static final class RecordingTransactionRunner implements TransactionRunner {

        private final java.util.List<TransactionOptions> options = new java.util.ArrayList<>();

        @Override
        public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
            this.options.add(options);
            return callback.execute();
        }
    }

    private static final class RecordingOutboxMessageStore implements OutboxMessageStore {

        private List<OutboxMessage> messages = List.of();
        private int claimBatchSize;
        private String claimerId;
        private final java.util.List<String> published = new java.util.ArrayList<>();

        @Override
        public void append(OutboxMessage message) {
        }

        @Override
        public List<OutboxMessage> claimDispatchable(int limit, String claimerId) {
            this.claimBatchSize = limit;
            this.claimerId = claimerId;
            return messages.subList(0, Math.min(limit, messages.size()));
        }

        @Override
        public java.util.List<io.huahill.jfoundry.application.outbox.OutboxDelivery> deliveries(
                java.util.Collection<String> eventIds) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void markAsPublished(String eventId, String claimToken) {
            published.add(eventId);
        }

        @Override
        public void markAsFailed(String eventId, String claimToken, String errorMessage, int maxRetries, BackoffStrategy backoff) {
        }

        @Override
        public void reactivate(String eventId) {
        }

        @Override
        public int recoverStuckDispatching(Instant cutoff) {
            return 0;
        }

        @Override
        public int deleteByStatusAndOccurredAtBefore(OutboxMessageStatus status, Instant cutoff, int batchSize) {
            return 0;
        }
    }
}
