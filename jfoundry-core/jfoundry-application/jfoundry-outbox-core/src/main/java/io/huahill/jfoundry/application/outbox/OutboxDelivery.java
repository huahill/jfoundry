package io.huahill.jfoundry.application.outbox;

import org.jspecify.annotations.Nullable;

/// Read-only delivery evidence without the serialized payload or ownership token.
public record OutboxDelivery(String eventId, String topic, @Nullable String payloadKey,
                             OutboxMessageStatus status, int retryCount) {
    public static OutboxDelivery from(OutboxMessage message) {
        return new OutboxDelivery(message.getEventId(), message.getTopic(), message.getPayloadKey(),
                message.getStatus(), message.getRetryCount());
    }
}
