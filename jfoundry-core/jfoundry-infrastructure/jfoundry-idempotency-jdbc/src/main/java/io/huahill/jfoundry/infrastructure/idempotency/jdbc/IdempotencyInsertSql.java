package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;
import org.jspecify.annotations.Nullable;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ServiceLoader;

record IdempotencyInsertSql(String dialectId, String template) implements IdempotencyInsertStrategy {

    private static final String INSERT = """
            INSERT INTO %s
                (id, scope, idempotency_key, fingerprint, status, claim_token,
                 created_at, updated_at, lease_expires_at, expires_at)
            VALUES (?, ?, ?, ?, 'IN_PROGRESS', ?, ?, ?, ?, ?)
            """;

    @Override
    public void insertIfAbsent(JdbcStatements sql,
                               String tableName,
                               String id,
                               String scope,
                               String idempotencyKey,
                               String fingerprint,
                               String claimToken,
                               Instant now,
                               Instant leaseExpiresAt,
                               @Nullable Instant expiresAt) throws SQLException {
        sql.write(template.formatted(tableName),
                id, scope, idempotencyKey, fingerprint, claimToken, now, now, leaseExpiresAt, expiresAt);
    }

    static IdempotencyInsertStrategy[] discover() {
        var strategies = new ArrayList<IdempotencyInsertStrategy>();
        strategies.add(new IdempotencyInsertSql("mysql", INSERT + " ON DUPLICATE KEY UPDATE id = id"));
        strategies.add(new IdempotencyInsertSql("postgresql", INSERT + " ON CONFLICT (scope, idempotency_key) DO NOTHING"));
        strategies.add(new H2IdempotencyInsert());
        ServiceLoader.load(IdempotencyInsertStrategy.class, IdempotencyInsertStrategy.class.getClassLoader())
                .forEach(strategies::add);
        return strategies.toArray(IdempotencyInsertStrategy[]::new);
    }
}
