package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/// Storage SPI for command idempotency records keyed uniquely by {@code (scope, key)}.
///
/// Persistent implementations must participate in the caller's active transaction when invoked
/// inside a transaction boundary and must never auto-create database tables.
public interface IdempotencyStore {

    /// Atomically checks or claims {@code (scope, key)} with the given command fingerprint and lease.
    IdempotencyClaim claim(IdempotencyScope scope,
                           IdempotencyKey key,
                           CommandFingerprint fingerprint,
                           Instant now,
                           Duration leaseDuration,
                           @Nullable Instant expiresAt,
                           IdempotencyClaimMode mode);

    /// Looks up the current record snapshot without modifying state.
    Optional<IdempotencyRecord> find(IdempotencyScope scope, IdempotencyKey key);

    /// Settles an {@link IdempotencyStatus#IN_PROGRESS} claim to {@link IdempotencyStatus#COMPLETED}
    /// if the supplied fencing {@code claimToken} still owns the record.
    boolean markCompleted(IdempotencyScope scope,
                          IdempotencyKey key,
                          String claimToken,
                          @Nullable String resultPayload,
                          @Nullable String resultType,
                          Instant now,
                          @Nullable Instant expiresAt);

    /// Settles an {@link IdempotencyStatus#IN_PROGRESS} claim to {@link IdempotencyStatus#FAILED_RETRYABLE}
    /// if the supplied fencing {@code claimToken} still owns the record.
    boolean markFailedRetryable(IdempotencyScope scope,
                                IdempotencyKey key,
                                String claimToken,
                                @Nullable String errorCode,
                                @Nullable String errorMessage,
                                Instant now);

    /// Settles an {@link IdempotencyStatus#IN_PROGRESS} claim to {@link IdempotencyStatus#OUTCOME_UNKNOWN}
    /// if the supplied fencing {@code claimToken} still owns the record.
    boolean markOutcomeUnknown(IdempotencyScope scope,
                               IdempotencyKey key,
                               String claimToken,
                               @Nullable String errorCode,
                               @Nullable String errorMessage,
                               Instant now);

    /// Transitions an {@link IdempotencyStatus#OUTCOME_UNKNOWN} record to {@link IdempotencyStatus#COMPLETED}
    /// after external reconciliation confirms the side effect succeeded.
    boolean reconcileCompleted(IdempotencyScope scope,
                               IdempotencyKey key,
                               CommandFingerprint fingerprint,
                               @Nullable String resultPayload,
                               @Nullable String resultType,
                               Instant now,
                               @Nullable Instant expiresAt);

    /// Atomically transitions an {@link IdempotencyStatus#OUTCOME_UNKNOWN} record back to
    /// {@link IdempotencyStatus#IN_PROGRESS} after external reconciliation confirms the side effect
    /// never executed.
    IdempotencyClaim claimReconciledRetry(IdempotencyScope scope,
                                          IdempotencyKey key,
                                          CommandFingerprint fingerprint,
                                          Instant now,
                                          Duration leaseDuration,
                                          @Nullable Instant expiresAt);

    /// Deletes up to {@code batchSize} expired terminal records ({@link IdempotencyStatus#COMPLETED}
    /// and {@link IdempotencyStatus#FAILED_RETRYABLE} with {@code expiresAt <= now}).
    ///
    /// {@link IdempotencyStatus#IN_PROGRESS} and {@link IdempotencyStatus#OUTCOME_UNKNOWN} records
    /// are never purged automatically.
    int purgeExpired(Instant now, int batchSize);
}
