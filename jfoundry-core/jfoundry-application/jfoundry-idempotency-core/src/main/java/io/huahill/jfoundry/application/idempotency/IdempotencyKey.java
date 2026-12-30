package io.huahill.jfoundry.application.idempotency;

/// Caller-supplied intent identifier stable across retries of the same command.
public record IdempotencyKey(String value) {

    public static final int MAX_LENGTH = 128;

    public IdempotencyKey {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Idempotency key must not be null or blank");
        }
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Idempotency key length must not exceed " + MAX_LENGTH);
        }
    }

    /// Creates a validated idempotency key.
    public static IdempotencyKey of(String value) {
        return new IdempotencyKey(value);
    }
}
