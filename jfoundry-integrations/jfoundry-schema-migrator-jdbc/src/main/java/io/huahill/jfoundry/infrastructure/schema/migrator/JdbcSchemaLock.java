package io.huahill.jfoundry.infrastructure.schema.migrator;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialectResolver;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;

import javax.sql.DataSource;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/// Database-scoped advisory lock coordinating schema migrations across instances, versions, and
/// datasource aliases pointing at the same physical tables.
///
/// Uses an independent connection from the {@link DataSource} so lock lifetime is never coupled to
/// application transactions and is automatically released by the database if the JVM crashes.
public final class JdbcSchemaLock {

    private static final long POLL_MILLIS = 100L;

    private JdbcSchemaLock() {
    }

    /// Attempts to acquire the database lock for the target's physical scope within {@code timeout}.
    public static Optional<LockHandle> tryAcquire(DataSource dataSource,
                                                  SchemaTarget target,
                                                  Duration timeout) throws SQLException {
        Objects.requireNonNull(dataSource, "dataSource must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(timeout, "timeout must not be null");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("lock timeout must be positive");
        }

        Connection connection = dataSource.getConnection();
        boolean acquired = false;
        try {
            connection.setAutoCommit(true);
            String dialectId = JdbcDialectResolver.defaults().resolve(connection.getMetaData()).id();
            String resolvedCatalog = resolveCatalog(connection, dialectId, target);
            String resolvedSchema = resolveSchema(connection, dialectId, target);
            String canonicalScope = target.canonicalLockScope(resolvedCatalog, resolvedSchema);

            if ("postgresql".equals(dialectId)) {
                long lockKey = pgLockKey(canonicalScope);
                if (tryAcquirePg(connection, lockKey, timeout)) {
                    acquired = true;
                    return Optional.of(new LockHandle(connection, dialectId, canonicalScope, lockKey, null));
                }
                return Optional.empty();
            }
            if ("mysql".equals(dialectId)) {
                String lockName = mysqlLockName(canonicalScope);
                if (tryAcquireMySql(connection, lockName, timeout)) {
                    acquired = true;
                    return Optional.of(new LockHandle(connection, dialectId, canonicalScope, 0L, lockName));
                }
                return Optional.empty();
            }
            throw new UnsupportedOperationException(
                    "Database-scoped schema migration lock is only supported for MySQL and PostgreSQL (dialect="
                            + dialectId + ")");
        } catch (Error | RuntimeException | SQLException failure) {
            if (!acquired) {
                closeQuietly(connection, failure);
            }
            throw failure;
        } finally {
            if (!acquired) {
                try {
                    if (!connection.isClosed()) {
                        connection.close();
                    }
                } catch (SQLException ignored) {
                    // Best-effort cleanup when lock was not acquired.
                }
            }
        }
    }

    static long pgLockKey(String canonicalScope) {
        byte[] hash = sha256(canonicalScope);
        return ByteBuffer.wrap(hash, 0, 8).getLong();
    }

    static String mysqlLockName(String canonicalScope) {
        String hex = HexFormat.of().formatHex(sha256(canonicalScope));
        // MySQL GET_LOCK names are limited to 64 characters.
        return "jf_schema_" + hex.substring(0, 48);
    }

    private static boolean tryAcquirePg(Connection connection, long key, Duration timeout) throws SQLException {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        while (true) {
            try (PreparedStatement ps = connection.prepareStatement("SELECT pg_try_advisory_lock(?)")) {
                ps.setLong(1, key);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next() && rs.getBoolean(1)) {
                        return true;
                    }
                }
            }
            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                return false;
            }
            try {
                Thread.sleep(Math.min(POLL_MILLIS, Math.max(1L, remainingNanos / 1_000_000L)));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }

    private static boolean tryAcquireMySql(Connection connection, String lockName, Duration timeout) throws SQLException {
        int seconds = Math.max(1, (int) Math.min(Integer.MAX_VALUE, (timeout.toMillis() + 999L) / 1000L));
        try (PreparedStatement ps = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
            ps.setString(1, lockName);
            ps.setInt(2, seconds);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Number result = (Number) rs.getObject(1);
                    return result != null && result.intValue() == 1;
                }
                return false;
            }
        }
    }

    static String resolveCatalog(Connection connection, String dialectId, SchemaTarget target) throws SQLException {
        if ("mysql".equals(dialectId)) {
            if (target.catalog() != null) return target.catalog();
            if (target.schema() != null) return target.schema();
        }
        if (target.catalog() != null) {
            return target.catalog();
        }
        String catalog = connection.getCatalog();
        return catalog != null ? catalog : "";
    }

    static String resolveSchema(Connection connection, String dialectId, SchemaTarget target) throws SQLException {
        if ("mysql".equals(dialectId)) {
            return "";
        }
        if (target.schema() != null) {
            return target.schema();
        }
        String schema = connection.getSchema();
        if (schema != null && !schema.isBlank()) {
            return schema;
        }
        if ("postgresql".equals(dialectId)) {
            try (PreparedStatement ps = connection.prepareStatement("SELECT current_schema()");
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getString(1) != null) {
                    return rs.getString(1);
                }
            }
        }
        return "";
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private static void closeQuietly(Connection connection, Throwable primary) {
        try {
            if (!connection.isClosed()) {
                connection.close();
            }
        } catch (Throwable cleanupFailure) {
            primary.addSuppressed(cleanupFailure);
        }
    }

    /// Active database lock handle; closing releases the advisory lock and closes the dedicated connection.
    public static final class LockHandle implements AutoCloseable {
        private final Connection connection;
        private final String dialectId;
        private final String canonicalScope;
        private final long pgKey;
        private final String mysqlName;
        private boolean closed;

        LockHandle(Connection connection, String dialectId, String canonicalScope, long pgKey, String mysqlName) {
            this.connection = connection;
            this.dialectId = dialectId;
            this.canonicalScope = canonicalScope;
            this.pgKey = pgKey;
            this.mysqlName = mysqlName;
        }

        public String canonicalScope() {
            return canonicalScope;
        }

        public String dialectId() {
            return dialectId;
        }

        @Override
        public void close() throws SQLException {
            if (closed) {
                return;
            }
            closed = true;
            SQLException primary = null;
            try {
                if (!connection.isClosed()) {
                    if ("postgresql".equals(dialectId)) {
                        try (PreparedStatement ps = connection.prepareStatement("SELECT pg_advisory_unlock(?)")) {
                            ps.setLong(1, pgKey);
                            ps.executeQuery().close();
                        }
                    } else if ("mysql".equals(dialectId) && mysqlName != null) {
                        try (PreparedStatement ps = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                            ps.setString(1, mysqlName);
                            ps.executeQuery().close();
                        }
                    }
                }
            } catch (SQLException failure) {
                primary = failure;
            } finally {
                try {
                    if (!connection.isClosed()) {
                        connection.close();
                    }
                } catch (SQLException closeFailure) {
                    if (primary != null) {
                        primary.addSuppressed(closeFailure);
                    } else {
                        primary = closeFailure;
                    }
                }
            }
            if (primary != null) {
                throw primary;
            }
        }
    }
}
