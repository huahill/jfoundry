package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import io.huahill.jfoundry.application.idempotency.CommandFingerprint;
import io.huahill.jfoundry.application.idempotency.IdempotencyClaim;
import io.huahill.jfoundry.application.idempotency.IdempotencyClaimMode;
import io.huahill.jfoundry.application.idempotency.IdempotencyKey;
import io.huahill.jfoundry.application.idempotency.IdempotencyRecord;
import io.huahill.jfoundry.application.idempotency.IdempotencyScope;
import io.huahill.jfoundry.application.idempotency.IdempotencyStatus;
import io.huahill.jfoundry.application.idempotency.IdempotencyStore;
import io.huahill.jfoundry.domain.identifier.UuidV7;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;
import org.jspecify.annotations.Nullable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/// Runtime-neutral JDBC {@link IdempotencyStore} sharing the caller's transaction-bound connection.
///
/// Does not auto-create tables. Applications install the schema from
/// {@code jfoundry/sql/idempotency/{mysql,postgresql}/create_idempotency_record.sql}.
public final class JdbcIdempotencyStore implements IdempotencyStore, SchemaContractProvider {

    public static final String LOGICAL_TABLE = "idempotency_record";
    public static final String DEFAULT_TABLE_PREFIX = TablePrefix.DEFAULT;

    private static final String LEASE_EXPIRED_CODE = "LEASE_EXPIRED";
    private static final String LEASE_EXPIRED_MESSAGE =
            "Previous remote execution lease expired before settlement";
    private static final String COLUMNS = """
            id, scope, idempotency_key, fingerprint, status, claim_token,
            result_payload, result_type, error_code, error_message,
            created_at, updated_at, lease_expires_at, expires_at
            """;

    private final JdbcConnectionAccess access;
    private final String tablePrefix;
    private final String tableName;
    private final Map<String, IdempotencyInsertStrategy> strategies;

    public JdbcIdempotencyStore(JdbcConnectionAccess access) {
        this(access, DEFAULT_TABLE_PREFIX, IdempotencyInsertSql.discover());
    }

    public JdbcIdempotencyStore(JdbcConnectionAccess access, String tablePrefix) {
        this(access, tablePrefix, IdempotencyInsertSql.discover());
    }

    /// Uses only the supplied insert strategies without {@link java.util.ServiceLoader} discovery.
    public JdbcIdempotencyStore(JdbcConnectionAccess access, String tablePrefix,
                                IdempotencyInsertStrategy... strategies) {
        this.access = Objects.requireNonNull(access, "access must not be null");
        this.tablePrefix = TablePrefix.validate(tablePrefix);
        this.tableName = TablePrefix.table(this.tablePrefix, LOGICAL_TABLE);
        var byId = new HashMap<String, IdempotencyInsertStrategy>();
        for (var strategy : strategies) {
            String id = strategy.dialectId();
            if (id.isBlank() || byId.putIfAbsent(id, strategy) != null) {
                throw new IllegalArgumentException("Blank or duplicate idempotency dialect id: " + id);
            }
        }
        this.strategies = Map.copyOf(byId);
    }

    /// Returns the configured SQL table prefix.
    @Override
    public String tablePrefix() {
        return tablePrefix;
    }

    @Override
    public SchemaDefinition schemaDefinition() {
        return IdempotencySchemaContract.definition();
    }

    /// Returns the resolved physical idempotency table name.
    public String tableName() {
        return tableName;
    }

    @Override
    public IdempotencyClaim claim(IdempotencyScope scope,
                                  IdempotencyKey key,
                                  CommandFingerprint fingerprint,
                                  Instant now,
                                  Duration leaseDuration,
                                  @Nullable Instant expiresAt,
                                  IdempotencyClaimMode mode) {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        Objects.requireNonNull(now, "now must not be null");
        Objects.requireNonNull(leaseDuration, "leaseDuration must not be null");
        Objects.requireNonNull(mode, "mode must not be null");
        if (!leaseDuration.isPositive()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }

        return access.execute(sql -> {
            sql.requireTransaction();
            String id = UuidV7.generateString();
            String token = UUID.randomUUID().toString();
            Instant leaseExpiresAt = now.plus(leaseDuration);

            var strategy = strategies.get(sql.dialect().id());
            if (strategy == null) {
                throw new IllegalStateException("Missing IdempotencyInsertStrategy for " + sql.dialect().id());
            }
            strategy.insertIfAbsent(sql, tableName, id, scope.value(), key.value(), fingerprint.value(),
                    token, now, leaseExpiresAt, expiresAt);

            StoredRow row = lockRow(sql, scope, key);
            if (id.equals(row.id()) && token.equals(row.record().claimToken())) {
                return IdempotencyClaim.acquired(token, row.record());
            }

            IdempotencyRecord existing = row.record();
            if (!existing.matchesFingerprint(fingerprint)) {
                return IdempotencyClaim.fingerprintConflict(existing);
            }

            return switch (existing.status()) {
                case COMPLETED -> IdempotencyClaim.completed(existing);
                case OUTCOME_UNKNOWN -> IdempotencyClaim.outcomeUnknown(existing);
                case FAILED_RETRYABLE -> reacquire(sql, scope, key, token, now, leaseExpiresAt, expiresAt,
                        "status = 'FAILED_RETRYABLE'");
                case IN_PROGRESS -> {
                    if (!existing.isLeaseExpired(now)) {
                        yield IdempotencyClaim.inProgress(existing);
                    }
                    if (mode == IdempotencyClaimMode.LOCAL) {
                        yield reacquire(sql, scope, key, token, now, leaseExpiresAt, expiresAt,
                                "status = 'IN_PROGRESS' AND lease_expires_at <= ?", now);
                    }
                    // Mode B: escalate expired lease to OUTCOME_UNKNOWN to forbid blind replay.
                    sql.write("""
                            UPDATE %s
                               SET status = 'OUTCOME_UNKNOWN',
                                   claim_token = NULL,
                                   lease_expires_at = NULL,
                                   error_code = ?,
                                   error_message = ?,
                                   updated_at = ?
                             WHERE scope = ? AND idempotency_key = ?
                               AND status = 'IN_PROGRESS' AND lease_expires_at <= ?
                            """.formatted(tableName),
                            LEASE_EXPIRED_CODE, LEASE_EXPIRED_MESSAGE, now,
                            scope.value(), key.value(), now);
                    yield IdempotencyClaim.outcomeUnknown(lockRow(sql, scope, key).record());
                }
            };
        });
    }

    @Override
    public Optional<IdempotencyRecord> find(IdempotencyScope scope, IdempotencyKey key) {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(key, "key must not be null");
        return access.execute(sql -> {
            List<StoredRow> rows = sql.query(
                    "SELECT " + COLUMNS + " FROM " + tableName + " WHERE scope = ? AND idempotency_key = ?",
                    JdbcIdempotencyStore::mapRow,
                    scope.value(), key.value());
            return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst().record());
        });
    }

    @Override
    public boolean markCompleted(IdempotencyScope scope,
                                 IdempotencyKey key,
                                 String claimToken,
                                 @Nullable String resultPayload,
                                 @Nullable String resultType,
                                 Instant now,
                                 @Nullable Instant expiresAt) {
        return access.execute(sql -> {
            sql.requireTransaction();
            return sql.write("""
                    UPDATE %s
                       SET status = 'COMPLETED',
                           claim_token = NULL,
                           lease_expires_at = NULL,
                           result_payload = ?,
                           result_type = ?,
                           error_code = NULL,
                           error_message = NULL,
                           updated_at = ?,
                           expires_at = ?
                     WHERE scope = ? AND idempotency_key = ?
                       AND status = 'IN_PROGRESS' AND claim_token = ?
                    """.formatted(tableName),
                    resultPayload, resultType, now, expiresAt,
                    scope.value(), key.value(), claimToken) == 1;
        });
    }

    @Override
    public boolean markFailedRetryable(IdempotencyScope scope,
                                       IdempotencyKey key,
                                       String claimToken,
                                       @Nullable String errorCode,
                                       @Nullable String errorMessage,
                                       Instant now) {
        return access.execute(sql -> {
            sql.requireTransaction();
            return sql.write("""
                    UPDATE %s
                       SET status = 'FAILED_RETRYABLE',
                           claim_token = NULL,
                           lease_expires_at = NULL,
                           error_code = ?,
                           error_message = ?,
                           updated_at = ?
                     WHERE scope = ? AND idempotency_key = ?
                       AND status = 'IN_PROGRESS' AND claim_token = ?
                    """.formatted(tableName),
                    errorCode, errorMessage, now,
                    scope.value(), key.value(), claimToken) == 1;
        });
    }

    @Override
    public boolean markOutcomeUnknown(IdempotencyScope scope,
                                      IdempotencyKey key,
                                      String claimToken,
                                      @Nullable String errorCode,
                                      @Nullable String errorMessage,
                                      Instant now) {
        return access.execute(sql -> {
            sql.requireTransaction();
            return sql.write("""
                    UPDATE %s
                       SET status = 'OUTCOME_UNKNOWN',
                           claim_token = NULL,
                           lease_expires_at = NULL,
                           error_code = ?,
                           error_message = ?,
                           updated_at = ?
                     WHERE scope = ? AND idempotency_key = ?
                       AND status = 'IN_PROGRESS' AND claim_token = ?
                    """.formatted(tableName),
                    errorCode, errorMessage, now,
                    scope.value(), key.value(), claimToken) == 1;
        });
    }

    @Override
    public boolean reconcileCompleted(IdempotencyScope scope,
                                      IdempotencyKey key,
                                      CommandFingerprint fingerprint,
                                      @Nullable String resultPayload,
                                      @Nullable String resultType,
                                      Instant now,
                                      @Nullable Instant expiresAt) {
        return access.execute(sql -> {
            sql.requireTransaction();
            return sql.write("""
                    UPDATE %s
                       SET status = 'COMPLETED',
                           claim_token = NULL,
                           lease_expires_at = NULL,
                           result_payload = ?,
                           result_type = ?,
                           error_code = NULL,
                           error_message = NULL,
                           updated_at = ?,
                           expires_at = ?
                     WHERE scope = ? AND idempotency_key = ?
                       AND fingerprint = ? AND status = 'OUTCOME_UNKNOWN'
                    """.formatted(tableName),
                    resultPayload, resultType, now, expiresAt,
                    scope.value(), key.value(), fingerprint.value()) == 1;
        });
    }

    @Override
    public IdempotencyClaim claimReconciledRetry(IdempotencyScope scope,
                                                 IdempotencyKey key,
                                                 CommandFingerprint fingerprint,
                                                 Instant now,
                                                 Duration leaseDuration,
                                                 @Nullable Instant expiresAt) {
        if (!leaseDuration.isPositive()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }
        return access.execute(sql -> {
            sql.requireTransaction();
            String token = UUID.randomUUID().toString();
            Instant leaseExpiresAt = now.plus(leaseDuration);
            StoredRow row = lockRow(sql, scope, key);
            IdempotencyRecord existing = row.record();
            if (!existing.matchesFingerprint(fingerprint)) {
                return IdempotencyClaim.fingerprintConflict(existing);
            }
            if (existing.status() == IdempotencyStatus.COMPLETED) {
                return IdempotencyClaim.completed(existing);
            }
            if (existing.status() == IdempotencyStatus.IN_PROGRESS) {
                return IdempotencyClaim.inProgress(existing);
            }
            return reacquire(sql, scope, key, token, now, leaseExpiresAt, expiresAt,
                    "status IN ('OUTCOME_UNKNOWN', 'FAILED_RETRYABLE')");
        });
    }

    @Override
    public int purgeExpired(Instant now, int batchSize) {
        Objects.requireNonNull(now, "now must not be null");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        return access.execute(sql -> {
            sql.requireTransaction();
            List<String> ids = sql.queryLimited(
                    "SELECT id FROM " + tableName
                            + " WHERE status IN ('COMPLETED', 'FAILED_RETRYABLE')"
                            + " AND expires_at IS NOT NULL AND expires_at <= ?"
                            + " ORDER BY expires_at, id",
                    batchSize,
                    row -> row.getString(1),
                    now);
            if (ids.isEmpty()) {
                return 0;
            }
            String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
            return sql.write(
                    "DELETE FROM " + tableName
                            + " WHERE id IN (" + placeholders + ") AND status IN ('COMPLETED', 'FAILED_RETRYABLE')",
                    ids.toArray());
        });
    }

    private IdempotencyClaim reacquire(JdbcStatements sql,
                                       IdempotencyScope scope,
                                       IdempotencyKey key,
                                       String token,
                                       Instant now,
                                       Instant leaseExpiresAt,
                                       @Nullable Instant expiresAt,
                                       String condition,
                                       Object... extraArgs) throws SQLException {
        Object[] args = new Object[6 + extraArgs.length];
        args[0] = token;
        args[1] = leaseExpiresAt;
        args[2] = now;
        args[3] = expiresAt;
        args[4] = scope.value();
        args[5] = key.value();
        System.arraycopy(extraArgs, 0, args, 6, extraArgs.length);

        int updated = sql.write("""
                UPDATE %s
                   SET status = 'IN_PROGRESS',
                       claim_token = ?,
                       lease_expires_at = ?,
                       result_payload = NULL,
                       result_type = NULL,
                       error_code = NULL,
                       error_message = NULL,
                       updated_at = ?,
                       expires_at = ?
                 WHERE scope = ? AND idempotency_key = ? AND %s
                """.formatted(tableName, condition), args);
        StoredRow current = lockRow(sql, scope, key);
        if (updated == 1) {
            return IdempotencyClaim.acquired(token, current.record());
        }
        return switch (current.record().status()) {
            case COMPLETED -> IdempotencyClaim.completed(current.record());
            case OUTCOME_UNKNOWN -> IdempotencyClaim.outcomeUnknown(current.record());
            case IN_PROGRESS -> IdempotencyClaim.inProgress(current.record());
            case FAILED_RETRYABLE -> throw new IllegalStateException("Failed to reacquire FAILED_RETRYABLE record");
        };
    }

    private StoredRow lockRow(JdbcStatements sql, IdempotencyScope scope, IdempotencyKey key) throws SQLException {
        String select = sql.dialect().selectForUpdate(COLUMNS, tableName, "scope = ? AND idempotency_key = ?");
        List<StoredRow> rows = sql.query(select, JdbcIdempotencyStore::mapRow, scope.value(), key.value());
        if (rows.isEmpty()) {
            throw new IllegalStateException("Idempotency record missing after insert for " + scope.value() + ":" + key.value());
        }
        return rows.getFirst();
    }

    private static StoredRow mapRow(ResultSet row) throws SQLException {
        String id = row.getString("id");
        IdempotencyRecord record = new IdempotencyRecord(
                IdempotencyScope.of(row.getString("scope")),
                IdempotencyKey.of(row.getString("idempotency_key")),
                CommandFingerprint.of(row.getString("fingerprint")),
                IdempotencyStatus.valueOf(row.getString("status")),
                row.getString("claim_token"),
                row.getString("result_payload"),
                row.getString("result_type"),
                row.getString("error_code"),
                row.getString("error_message"),
                Objects.requireNonNull(JdbcStatements.timestamp(row, "created_at")),
                Objects.requireNonNull(JdbcStatements.timestamp(row, "updated_at")),
                JdbcStatements.timestamp(row, "lease_expires_at"),
                JdbcStatements.timestamp(row, "expires_at"));
        return new StoredRow(id, record);
    }

    private record StoredRow(String id, IdempotencyRecord record) {
    }
}
