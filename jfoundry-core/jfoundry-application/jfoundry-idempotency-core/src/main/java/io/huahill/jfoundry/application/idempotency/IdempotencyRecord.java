package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/// Immutable snapshot of a stored idempotency record.
public record IdempotencyRecord(
        IdempotencyScope scope,
        IdempotencyKey key,
        CommandFingerprint fingerprint,
        IdempotencyStatus status,
        @Nullable String claimToken,
        @Nullable String resultPayload,
        @Nullable String resultType,
        @Nullable String errorCode,
        @Nullable String errorMessage,
        Instant createdAt,
        Instant updatedAt,
        @Nullable Instant leaseExpiresAt,
        @Nullable Instant expiresAt
) {

    public IdempotencyRecord {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public boolean isCompleted() {
        return status == IdempotencyStatus.COMPLETED;
    }

    public boolean isInProgress() {
        return status == IdempotencyStatus.IN_PROGRESS;
    }

    public boolean isFailedRetryable() {
        return status == IdempotencyStatus.FAILED_RETRYABLE;
    }

    public boolean isOutcomeUnknown() {
        return status == IdempotencyStatus.OUTCOME_UNKNOWN;
    }

    /// Returns whether an {@code IN_PROGRESS} lease has expired at or before {@code now}.
    public boolean isLeaseExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return status == IdempotencyStatus.IN_PROGRESS
                && leaseExpiresAt != null
                && !leaseExpiresAt.isAfter(now);
    }

    /// Returns whether this record's command fingerprint matches the supplied fingerprint.
    public boolean matchesFingerprint(CommandFingerprint other) {
        return fingerprint.matches(other);
    }
}
