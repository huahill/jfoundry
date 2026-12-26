package io.huahill.jfoundry.application.idempotency;

import io.huahill.jfoundry.application.exception.ConflictException;

import java.util.Objects;

/// Thrown when an idempotency key is reused within the same scope with a different command fingerprint.
public class IdempotencyConflictException extends ConflictException {

    public static final String PROBLEM_CODE = "idempotency.key-conflict";

    private final IdempotencyScope scope;
    private final IdempotencyKey key;

    public IdempotencyConflictException(IdempotencyScope scope, IdempotencyKey key) {
        super(PROBLEM_CODE,
                Objects.requireNonNull(scope, "scope must not be null").value(),
                Objects.requireNonNull(key, "key must not be null").value());
        this.scope = scope;
        this.key = key;
    }

    public IdempotencyScope scope() {
        return scope;
    }

    public IdempotencyKey key() {
        return key;
    }
}
