package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;
import org.jspecify.annotations.Nullable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

record Statements(JdbcStatements jdbc, String prefix) {
    <T> List<T> query(String sql, JdbcStatements.Read<T> reader, @Nullable Object... args) throws SQLException {
        return jdbc.query(sql.replace("#", prefix), reader, args);
    }

    int write(String sql, @Nullable Object... args) throws SQLException {
        return jdbc.write(sql.replace("#", prefix), normalize(args));
    }

    int[] writeBatch(String sql, List<@Nullable Object[]> batch) throws SQLException {
        if (batch.isEmpty()) return new int[0];
        var normalized = new java.util.ArrayList<@Nullable Object[]>(batch.size());
        for (var args : batch) normalized.add(normalize(args.clone()));
        return jdbc.writeBatch(sql.replace("#", prefix), normalized);
    }

    private static @Nullable Object[] normalize(@Nullable Object[] args) {
        for (int i = 0; i < args.length; i++) {
            if (Instant.MAX.equals(args[i])) args[i] = null;
        }
        return args;
    }

    static Instant instant(ResultSet row, String name) throws SQLException {
        var timestamp = JdbcStatements.timestamp(row, name);
        return timestamp == null ? Instant.MAX : timestamp;
    }

    static String text(ResultSet row, String name) throws SQLException {
        var value = row.getString(name);
        return value == null ? "" : value;
    }
}
