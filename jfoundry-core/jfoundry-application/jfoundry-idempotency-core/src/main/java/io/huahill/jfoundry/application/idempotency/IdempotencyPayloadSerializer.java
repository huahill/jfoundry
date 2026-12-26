package io.huahill.jfoundry.application.idempotency;

/// Framework-neutral JSON serializer SPI for lightweight idempotency result summaries.
///
/// Implementations must serialize compact JSON summaries and must never use Java native serialization.
public interface IdempotencyPayloadSerializer {

    /// Serializes a non-null result summary object into JSON text.
    String serialize(Object value);

    /// Deserializes JSON text into the requested result summary type.
    <T> T deserialize(String payload, Class<T> targetType);
}
