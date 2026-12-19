package io.huahill.jfoundry.infrastructure.workflow.jpa;

import io.huahill.jfoundry.infrastructure.workflow.relational.RelationalWorkflowStore;
import jakarta.persistence.EntityManager;

import java.sql.Connection;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/// Uses the transaction-bound EntityManager. The application retains ownership of the session and connection.
public final class JpaWorkflowStore extends RelationalWorkflowStore {
    private final Supplier<EntityManager> session;

    public JpaWorkflowStore(EntityManager session, String prefix) {
        this(() -> session, prefix);
        Objects.requireNonNull(session);
    }

    /// Resolve a container's transaction-scoped delegate on every access.
    public JpaWorkflowStore(Supplier<EntityManager> session, String prefix) {
        super(prefix);
        this.session = Objects.requireNonNull(session);
    }

    @Override
    protected <T> T connected(Function<Connection, T> action) {
        return session.get().<Connection, T>callWithConnection(action::apply);
    }
}
