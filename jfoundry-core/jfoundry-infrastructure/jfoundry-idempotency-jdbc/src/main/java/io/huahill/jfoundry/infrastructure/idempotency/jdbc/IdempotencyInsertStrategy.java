package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;
import org.jspecify.annotations.Nullable;

import java.sql.SQLException;
import java.time.Instant;

/// Dialect-specific atomic insert-if-absent operation for {@link JdbcIdempotencyStore}.
///
/// Additional dialects may be supplied through {@link java.util.ServiceLoader}.
public interface IdempotencyInsertStrategy {

    /// Matches {@link io.huahill.jfoundry.infrastructure.jdbc.JdbcDialect#id()}.
    String dialectId();

    /// Inserts an {@code IN_PROGRESS} row if no row exists for {@code (scope, idempotencyKey)};
    /// does nothing on duplicate {@code (scope, idempotencyKey)}.
    void insertIfAbsent(JdbcStatements sql,
                        String tableName,
                        String id,
                        String scope,
                        String idempotencyKey,
                        String fingerprint,
                        String claimToken,
                        Instant now,
                        Instant leaseExpiresAt,
                        @Nullable Instant expiresAt) throws SQLException;
}
