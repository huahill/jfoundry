package io.huahill.jfoundry.application.idempotency;

/// Logical namespace that isolates idempotency keys per command or use case.
public record IdempotencyScope(String value) {

    public static final int MAX_LENGTH = 128;

    public IdempotencyScope {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Idempotency scope must not be null or blank");
        }
        if (value.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Idempotency scope length must not exceed " + MAX_LENGTH);
        }
    }

    /// Creates a validated idempotency scope.
    public static IdempotencyScope of(String value) {
        return new IdempotencyScope(value);
    }
}
