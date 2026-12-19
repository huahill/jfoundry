package io.huahill.jfoundry.infrastructure.workflow.relational;

import org.jspecify.annotations.Nullable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

record Statements(Connection connection, String prefix) {
    @FunctionalInterface
    interface Read<T> { T apply(ResultSet row) throws SQLException; }

    private PreparedStatement prepare(String sql, @Nullable Object... args) throws SQLException {
        var statement = connection.prepareStatement(sql.replace("#", prefix));
        try {
            for (int i = 0; i < args.length; i++) {
                var value = args[i];
                if (value instanceof Enum<?> e) value = e.name();
                if (value instanceof Instant instant) value = instant.equals(Instant.MAX) ? null : Timestamp.from(instant);
                statement.setObject(i + 1, value);
            }
        } catch (SQLException | RuntimeException failure) {
            try { statement.close(); } catch (SQLException close) { failure.addSuppressed(close); }
            throw failure;
        }
        return statement;
    }

    <T> List<T> query(String sql, Read<T> reader, @Nullable Object... args) throws SQLException {
        try (var statement = prepare(sql, args); var rows = statement.executeQuery()) {
            var result = new ArrayList<T>();
            while (rows.next()) result.add(reader.apply(rows));
            return result;
        }
    }

    int write(String sql, @Nullable Object... args) throws SQLException {
        try (var statement = prepare(sql, args)) {
            return statement.executeUpdate();
        }
    }

    static Instant instant(ResultSet row, String name) throws SQLException {
        var timestamp = row.getTimestamp(name);
        return timestamp == null ? Instant.MAX : timestamp.toInstant();
    }

    static String text(ResultSet row, String name) throws SQLException {
        var value = row.getString(name);
        return value == null ? "" : value;
    }
}
