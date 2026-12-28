package io.huahill.jfoundry.infrastructure.schema.migrator;

import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import org.jspecify.annotations.Nullable;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/// Manages the lightweight framework schema history table ({@code <prefix>schema_history}).
///
/// The history table is never created or written during read-only inspection or {@code MANUAL} mode.
final class JdbcSchemaHistory {

    static final String LOGICAL_TABLE = "schema_history";

    record HistoryRecord(
            String stepId,
            String version,
            @Nullable String scriptResource,
            @Nullable String checksum,
            String status
    ) {}

    private JdbcSchemaHistory() {
    }

    static boolean exists(Connection connection, SchemaTarget target, String dialectId) throws SQLException {
        String table = target.resolveTable(LOGICAL_TABLE);
        if ("postgresql".equals(dialectId)) {
            String schema = JdbcSchemaLock.resolveSchema(connection, dialectId, target);
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT 1
                      FROM pg_catalog.pg_class c
                      JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
                     WHERE n.nspname = ? AND lower(c.relname) = lower(?) AND c.relkind IN ('r', 'p')
                    """)) {
                ps.setString(1, schema);
                ps.setString(2, table);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
        if ("mysql".equals(dialectId)) {
            String db = JdbcSchemaLock.resolveCatalog(connection, dialectId, target);
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT 1
                      FROM information_schema.TABLES
                     WHERE TABLE_SCHEMA = ? AND LOWER(TABLE_NAME) = LOWER(?) AND TABLE_TYPE = 'BASE TABLE'
                    """)) {
                ps.setString(1, db);
                ps.setString(2, table);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        }
        return false;
    }

    /// Reads previously succeeded/baseline steps without creating any table.
    static Map<String, HistoryRecord> readSucceeded(Connection connection,
                                                    SchemaTarget target,
                                                    String capability,
                                                    String targetScope,
                                                    String dialectId) throws SQLException {
        if (!exists(connection, target, dialectId)) {
            return Map.of();
        }
        String qualifiedTable = qualifiedTable(connection, target, dialectId);
        var result = new LinkedHashMap<String, HistoryRecord>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT step_id, version, script_resource, checksum, status FROM " + qualifiedTable
                        + " WHERE capability = ? AND target_scope = ? AND status IN ('SUCCEEDED', 'BASELINE')"
                        + " ORDER BY executed_at ASC")) {
            ps.setString(1, capability);
            ps.setString(2, targetScope);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    var record = new HistoryRecord(
                            rs.getString(1),
                            rs.getString(2),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5));
                    result.put(record.stepId(), record);
                }
            }
        }
        return result;
    }

    static void ensureTable(Connection connection, SchemaTarget target, String dialectId) throws SQLException {
        if (exists(connection, target, dialectId)) {
            return;
        }
        String qualifiedTable = qualifiedTable(connection, target, dialectId);
        String tsType = "mysql".equals(dialectId) ? "DATETIME(6)" : "TIMESTAMP(6)";
        String ddl = """
                CREATE TABLE %s (
                    id              VARCHAR(64)   PRIMARY KEY,
                    capability      VARCHAR(64)   NOT NULL,
                    version         VARCHAR(32)   NOT NULL,
                    step_id         VARCHAR(128)  NOT NULL,
                    target_scope    VARCHAR(255)  NOT NULL,
                    script_resource VARCHAR(255),
                    checksum        VARCHAR(64),
                    status          VARCHAR(32)   NOT NULL,
                    executed_at     %s            NOT NULL,
                    duration_ms     BIGINT        NOT NULL,
                    detail          VARCHAR(2000)
                )
                """.formatted(qualifiedTable, tsType);
        try (Statement st = connection.createStatement()) {
            st.execute(ddl);
        }
    }

    static void record(Connection connection,
                       SchemaTarget target,
                       String dialectId,
                       String capability,
                       String version,
                       String stepId,
                       String targetScope,
                       @Nullable String scriptResource,
                       @Nullable String checksum,
                       String status,
                       long durationMs,
                       @Nullable String detail) throws SQLException {
        String qualifiedTable = qualifiedTable(connection, target, dialectId);
        String safeDetail = detail != null && detail.length() > 1900 ? detail.substring(0, 1900) : detail;
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO " + qualifiedTable
                        + " (id, capability, version, step_id, target_scope, script_resource, checksum,"
                        + " status, executed_at, duration_ms, detail)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, UUID.randomUUID().toString());
            ps.setString(2, capability);
            ps.setString(3, version);
            ps.setString(4, stepId);
            ps.setString(5, targetScope);
            ps.setString(6, scriptResource);
            ps.setString(7, checksum);
            ps.setString(8, status);
            ps.setTimestamp(9, Timestamp.from(Instant.now()));
            ps.setLong(10, Math.max(0L, durationMs));
            ps.setString(11, safeDetail);
            ps.executeUpdate();
        }
    }

    private static String qualifiedTable(Connection connection, SchemaTarget target, String dialectId)
            throws SQLException {
        String table = SqlScriptResources.quoteIdentifier(target.resolveTable(LOGICAL_TABLE), dialectId);
        if ("postgresql".equals(dialectId)) {
            String schema = JdbcSchemaLock.resolveSchema(connection, dialectId, target);
            if (!schema.isBlank()) {
                return SqlScriptResources.quoteIdentifier(schema, dialectId) + "." + table;
            }
        } else if ("mysql".equals(dialectId)) {
            String db = JdbcSchemaLock.resolveCatalog(connection, dialectId, target);
            if (!db.isBlank()) {
                return SqlScriptResources.quoteIdentifier(db, dialectId) + "." + table;
            }
        }
        return table;
    }
}
