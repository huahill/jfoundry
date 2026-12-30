package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.Objects;

/// Per-command idempotency request parameters.
public record IdempotencyRequest(
        IdempotencyScope scope,
        IdempotencyKey key,
        CommandFingerprint fingerprint,
        @Nullable Duration leaseDuration,
        @Nullable Duration retentionDuration
) {

    public IdempotencyRequest {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        if (leaseDuration != null && !leaseDuration.isPositive()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }
        if (retentionDuration != null && !retentionDuration.isPositive()) {
            throw new IllegalArgumentException("retentionDuration must be positive");
        }
    }

    /// Creates a request using the executor's default lease and retention durations.
    public static IdempotencyRequest of(String scope, String key, CommandFingerprint fingerprint) {
        return new IdempotencyRequest(IdempotencyScope.of(scope), IdempotencyKey.of(key), fingerprint, null, null);
    }

    /// Creates a request using the executor's default lease and retention durations.
    public static IdempotencyRequest of(IdempotencyScope scope, IdempotencyKey key, CommandFingerprint fingerprint) {
        return new IdempotencyRequest(scope, key, fingerprint, null, null);
    }

    /// Returns a copy with an explicit lease duration override.
    public IdempotencyRequest withLease(Duration leaseDuration) {
        return new IdempotencyRequest(scope, key, fingerprint,
                Objects.requireNonNull(leaseDuration, "leaseDuration must not be null"), retentionDuration);
    }

    /// Returns a copy with an explicit retention duration override.
    public IdempotencyRequest withRetention(Duration retentionDuration) {
        return new IdempotencyRequest(scope, key, fingerprint, leaseDuration,
                Objects.requireNonNull(retentionDuration, "retentionDuration must not be null"));
    }
}
