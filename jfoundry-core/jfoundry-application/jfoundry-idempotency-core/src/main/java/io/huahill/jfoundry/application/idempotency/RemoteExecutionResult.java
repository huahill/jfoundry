package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/// Explicit settlement result returned by a Mode B remote side-effect action.
public sealed interface RemoteExecutionResult<T>
        permits RemoteExecutionResult.Completed,
                RemoteExecutionResult.RetryableFailure,
                RemoteExecutionResult.OutcomeUnknown {

    /// Remote execution succeeded with the given lightweight result summary.
    static <T> Completed<T> completed(@Nullable T result) {
        return new Completed<>(result);
    }

    /// Remote execution failed with confirmation that the side effect did not occur and may be retried.
    static <T> RetryableFailure<T> retryableFailure(String errorCode, @Nullable String errorMessage,
                                                    RuntimeException exceptionToThrow) {
        return new RetryableFailure<>(errorCode, errorMessage, exceptionToThrow);
    }

    /// Remote execution ended ambiguously (such as timeout or 5xx) and must not be blindly replayed.
    static <T> OutcomeUnknown<T> outcomeUnknown(String errorCode, @Nullable String errorMessage,
                                                @Nullable Throwable cause) {
        return new OutcomeUnknown<>(errorCode, errorMessage, cause);
    }

    record Completed<T>(@Nullable T result) implements RemoteExecutionResult<T> {
    }

    record RetryableFailure<T>(
            String errorCode,
            @Nullable String errorMessage,
            RuntimeException exceptionToThrow
    ) implements RemoteExecutionResult<T> {
        public RetryableFailure {
            if (errorCode == null || errorCode.isBlank()) {
                throw new IllegalArgumentException("errorCode must not be null or blank");
            }
            Objects.requireNonNull(exceptionToThrow, "exceptionToThrow must not be null");
        }
    }

    record OutcomeUnknown<T>(
            String errorCode,
            @Nullable String errorMessage,
            @Nullable Throwable cause
    ) implements RemoteExecutionResult<T> {
        public OutcomeUnknown {
            if (errorCode == null || errorCode.isBlank()) {
                throw new IllegalArgumentException("errorCode must not be null or blank");
            }
        }
    }
}
