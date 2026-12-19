package io.huahill.jfoundry.infrastructure.jdbc;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.function.Function;

/// Borrows a connection for the callback only. The caller owns the session and transaction.
public interface JdbcConnectionAccess {
    <T> T connected(Function<Connection, T> action);

    @FunctionalInterface
    interface Operation<T> {
        T apply(JdbcStatements statements) throws SQLException;
    }

    default <T> T execute(Operation<T> operation) {
        return connected(connection -> {
            try {
                return operation.apply(new JdbcStatements(connection));
            } catch (SQLException failure) {
                throw new IllegalStateException("JDBC store operation failed", failure);
            }
        });
    }

    static JdbcConnectionAccess borrowed(Connection connection) {
        return new JdbcConnectionAccess() {
            @Override
            public <T> T connected(Function<Connection, T> action) {
                return action.apply(connection);
            }
        };
    }
}
