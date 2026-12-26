package io.huahill.jfoundry.application.idempotency;

/// Atomic outcome of attempting to claim an idempotency key.
public enum IdempotencyClaimOutcome {

    /// The caller acquired exclusive execution ownership with a fresh claim token.
    ACQUIRED,

    /// A matching record is already {@link IdempotencyStatus#COMPLETED} and ready for replay.
    COMPLETED,

    /// A matching record is currently {@link IdempotencyStatus#IN_PROGRESS} under an active lease.
    IN_PROGRESS,

    /// An existing record for the same scope and key has a different command fingerprint.
    FINGERPRINT_CONFLICT,

    /// A matching record is in {@link IdempotencyStatus#OUTCOME_UNKNOWN} and requires reconciliation.
    OUTCOME_UNKNOWN
}
