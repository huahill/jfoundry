package io.huahill.jfoundry.infrastructure.jdbc;

import org.jspecify.annotations.Nullable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class JdbcStatements {
    private final Connection connection;
    private final JdbcDialect dialect;

    JdbcStatements(Connection connection, JdbcDialectResolver resolver) throws SQLException {
        this.connection = connection;
        this.dialect = resolver.resolve(connection.getMetaData());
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
            bind(statement, args);
        } catch (SQLException | RuntimeException failure) {
            try { statement.close(); } catch (SQLException close) { failure.addSuppressed(close); }
            throw failure;
        }
        return statement;
    }

    private static void bind(PreparedStatement statement, @Nullable Object[] args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            var value = args[i];
            if (value instanceof Enum<?> e) value = e.name();
            if (value instanceof Instant instant) value = Timestamp.from(instant);
            statement.setObject(i + 1, value);
        }
    }

    public <T> List<T> query(String sql, Read<T> reader, @Nullable Object... args) throws SQLException {
        try (var statement = prepare(sql, args); var rows = statement.executeQuery()) {
            var result = new ArrayList<T>();
            while (rows.next()) result.add(reader.apply(rows));
            return result;
        }
    }

    public <T> List<T> queryLimited(String sql, int rows, Read<T> reader, @Nullable Object... args)
            throws SQLException {
        if (rows <= 0) throw new IllegalArgumentException("Row limit must be positive");
        var limited = dialect.limit(new JdbcQuery(sql, Arrays.asList(args)), rows);
        return query(limited.sql(), reader, limited.parameters().toArray());
    }

    public <T> List<T> queryLimitedForUpdateSkipLocked(String sql, int rows, Read<T> reader, @Nullable Object... args)
            throws SQLException {
        if (rows <= 0) throw new IllegalArgumentException("Row limit must be positive");
        var limited = dialect.limitForUpdateSkipLocked(new JdbcQuery(sql, Arrays.asList(args)), rows);
        return query(limited.sql(), reader, limited.parameters().toArray());
    }

    public int write(String sql, @Nullable Object... args) throws SQLException {
        try (var statement = prepare(sql, args)) {
            return statement.executeUpdate();
        }
    }

    public int[] writeBatch(String sql, List<@Nullable Object[]> batch) throws SQLException {
        if (batch.isEmpty()) return new int[0];
        try (var statement = connection.prepareStatement(sql)) {
            for (var args : batch) {
                bind(statement, args);
                statement.addBatch();
            }
            return statement.executeBatch();
        }
    }

    public static @Nullable Instant timestamp(ResultSet row, String name) throws SQLException {
        var value = row.getTimestamp(name);
        return value == null ? null : value.toInstant();
    }
}
