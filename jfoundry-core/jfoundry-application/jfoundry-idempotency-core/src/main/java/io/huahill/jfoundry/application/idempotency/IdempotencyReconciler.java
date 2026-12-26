package io.huahill.jfoundry.application.idempotency;

/// Optional business reconciliation hook invoked outside database transactions for
/// {@link IdempotencyStatus#OUTCOME_UNKNOWN} records in Mode B.
@FunctionalInterface
public interface IdempotencyReconciler<T> {

    /// Queries the remote system to verify whether the previous attempt completed or never executed.
    ReconciliationOutcome<T> reconcile(IdempotencyRecord unknownRecord);
}
