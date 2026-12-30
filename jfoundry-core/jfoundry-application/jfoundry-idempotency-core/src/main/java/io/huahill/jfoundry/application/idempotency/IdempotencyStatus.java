package io.huahill.jfoundry.application.idempotency;

/// Lifecycle status of an idempotency record.
public enum IdempotencyStatus {

    /// Execution has been claimed and is currently running under an active lease.
    IN_PROGRESS,

    /// Execution completed and any lightweight result summary has been persisted for replay.
    COMPLETED,

    /// Execution failed with a confirmed retryable outcome; the same key and fingerprint may retry.
    FAILED_RETRYABLE,

    /// Remote side-effect execution ended ambiguously and must not be replayed without reconciliation.
    OUTCOME_UNKNOWN
}
