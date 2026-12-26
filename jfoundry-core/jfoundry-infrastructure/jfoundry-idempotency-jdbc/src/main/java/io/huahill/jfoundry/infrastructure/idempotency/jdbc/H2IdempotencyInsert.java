package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;
import org.jspecify.annotations.Nullable;

import java.sql.SQLException;
import java.time.Instant;

final class H2IdempotencyInsert implements IdempotencyInsertStrategy {

    private static final IdempotencyInsertSql MERGE = new IdempotencyInsertSql("h2", """
            MERGE INTO %s t
            USING (VALUES (CAST(? AS VARCHAR), CAST(? AS VARCHAR), CAST(? AS VARCHAR), CAST(? AS VARCHAR),
                   CAST(? AS VARCHAR), CAST(? AS TIMESTAMP), CAST(? AS TIMESTAMP),
                   CAST(? AS TIMESTAMP), CAST(? AS TIMESTAMP)))
                s(id, scope, ikey, fp, token, created, updated, lease_exp, exp)
            ON (t.scope = s.scope AND t.idempotency_key = s.ikey)
            WHEN NOT MATCHED THEN INSERT
                (id, scope, idempotency_key, fingerprint, status, claim_token,
                 created_at, updated_at, lease_expires_at, expires_at)
            VALUES (s.id, s.scope, s.ikey, s.fp, 'IN_PROGRESS', s.token, s.created, s.updated, s.lease_exp, s.exp)
            """);

    @Override
    public String dialectId() {
        return MERGE.dialectId();
    }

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
        try {
            MERGE.insertIfAbsent(sql, tableName, id, scope, idempotencyKey, fingerprint,
                    claimToken, now, leaseExpiresAt, expiresAt);
        } catch (SQLException failure) {
            // H2 can evaluate WHEN NOT MATCHED before a concurrent winner commits. Re-evaluate once.
            if (!"23505".equals(failure.getSQLState())) {
                throw failure;
            }
            MERGE.insertIfAbsent(sql, tableName, id, scope, idempotencyKey, fingerprint,
                    claimToken, now, leaseExpiresAt, expiresAt);
        }
    }
}
