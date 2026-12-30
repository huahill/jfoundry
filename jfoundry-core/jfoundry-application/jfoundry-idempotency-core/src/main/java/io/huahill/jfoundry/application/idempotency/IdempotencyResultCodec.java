package io.huahill.jfoundry.application.idempotency;

import java.util.Objects;

/// Explicit lightweight JSON or text codec for persisting and replaying idempotent command result summaries.
///
/// Implementations must not rely on Java native serialization object graphs.
public interface IdempotencyResultCodec<T> {

    /// Encodes a command result summary to a compact persisted representation (typically JSON).
    String encode(T value);

    /// Restores a command result summary from its persisted representation.
    T decode(String payload);

    /// Optional logical result type name recorded alongside the persisted payload.
    default String resultType() {
        return "";
    }

    /// Pass-through codec for plain text or pre-encoded JSON strings.
    static IdempotencyResultCodec<String> string() {
        return new IdempotencyResultCodec<>() {
            @Override
            public String encode(String value) {
                return Objects.requireNonNull(value, "value must not be null");
            }

            @Override
            public String decode(String payload) {
                return Objects.requireNonNull(payload, "payload must not be null");
            }

            @Override
            public String resultType() {
                return String.class.getName();
            }
        };
    }

    /// Adapts a typed {@link IdempotencyPayloadSerializer} to an explicit {@link IdempotencyResultCodec}.
    static <T> IdempotencyResultCodec<T> from(IdempotencyPayloadSerializer serializer, Class<T> targetType) {
        Objects.requireNonNull(serializer, "serializer must not be null");
        Objects.requireNonNull(targetType, "targetType must not be null");
        return new IdempotencyResultCodec<>() {
            @Override
            public String encode(T value) {
                return serializer.serialize(Objects.requireNonNull(value, "value must not be null"));
            }

            @Override
            public T decode(String payload) {
                return serializer.deserialize(Objects.requireNonNull(payload, "payload must not be null"), targetType);
            }

            @Override
            public String resultType() {
                return targetType.getName();
            }
        };
    }
}
