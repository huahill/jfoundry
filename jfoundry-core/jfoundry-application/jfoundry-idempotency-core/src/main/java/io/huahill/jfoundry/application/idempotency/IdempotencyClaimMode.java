package io.huahill.jfoundry.application.idempotency;

/// Execution mode governing how expired {@link IdempotencyStatus#IN_PROGRESS} leases are handled during claim.
public enum IdempotencyClaimMode {

    /// Mode A: local transactional write sharing the caller's database transaction.
    /// Expired leases may be reclaimed because uncommitted local writes roll back with the transaction.
    LOCAL,

    /// Mode B: external remote side-effect write spanning two short transactions.
    /// Expired leases escalate to {@link IdempotencyStatus#OUTCOME_UNKNOWN} instead of blind reclaim.
    REMOTE
}
