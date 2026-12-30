package io.huahill.jfoundry.application.idempotency;

import io.huahill.jfoundry.application.exception.ConflictException;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Objects;

/// Thrown when a command with the same scope, key, and fingerprint is already executing under an active lease.
public class IdempotencyInProgressException extends ConflictException {

    public static final String PROBLEM_CODE = "idempotency.in-progress";

    private final IdempotencyScope scope;
    private final IdempotencyKey key;
    private final @Nullable Instant leaseExpiresAt;

    public IdempotencyInProgressException(IdempotencyScope scope, IdempotencyKey key,
                                          @Nullable Instant leaseExpiresAt) {
        super(PROBLEM_CODE,
                Objects.requireNonNull(scope, "scope must not be null").value(),
                Objects.requireNonNull(key, "key must not be null").value());
        this.scope = scope;
        this.key = key;
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public IdempotencyScope scope() {
        return scope;
    }

    public IdempotencyKey key() {
        return key;
    }

    public @Nullable Instant leaseExpiresAt() {
        return leaseExpiresAt;
    }
}
