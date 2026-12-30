package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

/// Result of reconciling an {@link IdempotencyStatus#OUTCOME_UNKNOWN} record against an external system.
public sealed interface ReconciliationOutcome<T>
        permits ReconciliationOutcome.ConfirmedCompleted,
                ReconciliationOutcome.ConfirmedNotExecuted,
                ReconciliationOutcome.StillUnknown {

    /// External verification confirmed that the remote mutation already succeeded.
    static <T> ConfirmedCompleted<T> confirmedCompleted(@Nullable T result) {
        return new ConfirmedCompleted<>(result);
    }

    /// External verification confirmed that the remote mutation did not happen and execution may proceed.
    static <T> ConfirmedNotExecuted<T> confirmedNotExecuted() {
        return new ConfirmedNotExecuted<>(null);
    }

    /// External verification confirmed that the remote mutation did not happen, with an optional diagnostic reason.
    static <T> ConfirmedNotExecuted<T> confirmedNotExecuted(@Nullable String reason) {
        return new ConfirmedNotExecuted<>(reason);
    }

    /// External state still cannot be confirmed; blind replay remains blocked.
    static <T> StillUnknown<T> stillUnknown(@Nullable String errorCode, @Nullable String detail) {
        return new StillUnknown<>(errorCode, detail);
    }

    record ConfirmedCompleted<T>(@Nullable T result) implements ReconciliationOutcome<T> {
    }

    record ConfirmedNotExecuted<T>(@Nullable String reason) implements ReconciliationOutcome<T> {
    }

    record StillUnknown<T>(@Nullable String errorCode, @Nullable String detail) implements ReconciliationOutcome<T> {
    }
}
