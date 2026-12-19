package io.huahill.jfoundry.infrastructure.jdbc;

import org.jspecify.annotations.Nullable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class JdbcStatements {
    private final Connection connection;
    private final JdbcDialect dialect;

    JdbcStatements(Connection connection) throws SQLException {
        this.connection = connection;
        this.dialect = JdbcDialect.forProduct(connection.getMetaData().getDatabaseProductName());
    }

    public JdbcDialect dialect() { return dialect; }

    public void requireTransaction() throws SQLException {
        if (connection.getAutoCommit()) throw new IllegalStateException("Active transaction required");
    }

    @FunctionalInterface
    public interface Read<T> { T apply(ResultSet row) throws SQLException; }

    private PreparedStatement prepare(String sql, @Nullable Object... args) throws SQLException {
        var statement = connection.prepareStatement(sql);
        try {
            for (int i = 0; i < args.length; i++) {
                var value = args[i];
                if (value instanceof Enum<?> e) value = e.name();
                if (value instanceof Instant instant) value = Timestamp.from(instant);
                statement.setObject(i + 1, value);
            }
        } catch (SQLException | RuntimeException failure) {
            try { statement.close(); } catch (SQLException close) { failure.addSuppressed(close); }
            throw failure;
        }
        return statement;
    }

    public <T> List<T> query(String sql, Read<T> reader, @Nullable Object... args) throws SQLException {
        try (var statement = prepare(sql, args); var rows = statement.executeQuery()) {
            var result = new ArrayList<T>();
            while (rows.next()) result.add(reader.apply(rows));
            return result;
        }
    }

    public int write(String sql, @Nullable Object... args) throws SQLException {
        try (var statement = prepare(sql, args)) {
            return statement.executeUpdate();
        }
    }

    public static @Nullable Instant timestamp(ResultSet row, String name) throws SQLException {
        var value = row.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }
}
