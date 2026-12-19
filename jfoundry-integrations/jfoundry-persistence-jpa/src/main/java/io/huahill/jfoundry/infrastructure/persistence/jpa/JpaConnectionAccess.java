package io.huahill.jfoundry.infrastructure.persistence.jpa;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import jakarta.persistence.EntityManager;

import java.sql.Connection;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/// Uses the transaction-bound EntityManager. The application retains ownership of the session and connection.
public final class JpaConnectionAccess implements JdbcConnectionAccess {
    private final Supplier<EntityManager> session;

    public JpaConnectionAccess(EntityManager session) {
        this(() -> session);
        Objects.requireNonNull(session);
    }

    /// Resolve a container's transaction-scoped delegate on every access.
    public JpaConnectionAccess(Supplier<EntityManager> session) {
        this.session = Objects.requireNonNull(session);
    }

    @Override
    public <T> T connected(Function<Connection, T> action) {
        return session.get().<Connection, T>callWithConnection(action::apply);
    }
}
