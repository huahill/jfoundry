package io.huahill.jfoundry.application.workflow;

/// Signals a transient persistence contention failure (such as a database deadlock or
/// serialization rollback) that may succeed when retried in a fresh transaction.
public final class TransientWorkflowStoreException extends RuntimeException {

    public TransientWorkflowStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
