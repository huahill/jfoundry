package io.huahill.jfoundry.application.idempotency;

import io.huahill.jfoundry.application.exception.ConflictException;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/// Thrown when a remote side-effect execution ended ambiguously and cannot be automatically replayed.
///
/// Callers must reconcile or verify the external state before issuing further mutations.
public class IdempotencyOutcomeUnknownException extends ConflictException {

    public static final String PROBLEM_CODE = "idempotency.outcome-unknown";

    private final IdempotencyScope scope;
    private final IdempotencyKey key;
    private final @Nullable String errorCode;
    private final @Nullable String errorMessage;

    public IdempotencyOutcomeUnknownException(IdempotencyScope scope, IdempotencyKey key,
                                              @Nullable String errorCode, @Nullable String errorMessage) {
        this(scope, key, errorCode, errorMessage, null);
    }

    public IdempotencyOutcomeUnknownException(IdempotencyScope scope, IdempotencyKey key,
                                              @Nullable String errorCode, @Nullable String errorMessage,
                                              @Nullable Throwable cause) {
        super(PROBLEM_CODE,
                Objects.requireNonNull(scope, "scope must not be null").value(),
                Objects.requireNonNull(key, "key must not be null").value());
        this.scope = scope;
        this.key = key;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        if (cause != null) {
            initCause(cause);
        }
    }

    public IdempotencyScope scope() {
        return scope;
    }

    public IdempotencyKey key() {
        return key;
    }

    public @Nullable String errorCode() {
        return errorCode;
    }

    public @Nullable String errorMessage() {
        return errorMessage;
    }
}
