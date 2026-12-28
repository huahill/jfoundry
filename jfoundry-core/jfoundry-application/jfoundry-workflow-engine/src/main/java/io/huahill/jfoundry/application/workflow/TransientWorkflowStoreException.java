package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.application.exception.ExternalAccessException;

import java.io.Serial;

/// Signals a transient persistence contention failure (such as a database deadlock or
/// serialization rollback) that may succeed when retried in a fresh transaction.
///
/// Extends {@link ExternalAccessException} so that if retries are exhausted on a caller
/// boundary, diagnostic details stay masked and HTTP adapters map it to {@code 503}.
public final class TransientWorkflowStoreException extends ExternalAccessException {

    @Serial
    private static final long serialVersionUID = 1L;

    public TransientWorkflowStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
