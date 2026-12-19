package io.huahill.jfoundry.infrastructure.workflow.jpa;

import io.huahill.jfoundry.infrastructure.workflow.relational.RelationalWorkflowStore;
import jakarta.persistence.EntityManager;

import java.sql.Connection;
import java.util.Objects;
import java.util.function.Function;

/// Uses the transaction-bound EntityManager. The application retains ownership of the session and connection.
public final class JpaWorkflowStore extends RelationalWorkflowStore {
    private final EntityManager session;

    public JpaWorkflowStore(EntityManager session, String prefix) {
        super(prefix);
        this.session = Objects.requireNonNull(session);
    }

    @Override
    protected <T> T connected(Function<Connection, T> action) {
        return session.<Connection,T>callWithConnection(action::apply);
    }
}
