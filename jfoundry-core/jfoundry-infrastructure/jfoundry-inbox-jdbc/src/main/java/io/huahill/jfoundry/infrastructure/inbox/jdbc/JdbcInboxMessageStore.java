package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.application.inbox.InboxClaim;
import io.huahill.jfoundry.application.inbox.InboxClaimSource;
import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialect;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public final class JdbcInboxMessageStore implements InboxMessageStore {
    private final JdbcConnectionAccess access;

    public JdbcInboxMessageStore(JdbcConnectionAccess access) {
        this.access = access;
    }

    private static String insertIfAbsent(JdbcDialect dialect) {
        String insert = """
                INSERT INTO jfoundry_inbox_message
                    (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
                VALUES (?, ?, ?, 'PROCESSING', ?, ?, ?, ?)
                """;
        return switch (dialect) {
            case MYSQL -> insert + " ON DUPLICATE KEY UPDATE id = id";
            case POSTGRESQL -> insert + " ON CONFLICT (consumer_name, message_id) DO NOTHING";
            case H2 -> """
                    MERGE INTO jfoundry_inbox_message t
                    USING (VALUES (CAST(? AS VARCHAR), CAST(? AS VARCHAR), CAST(? AS VARCHAR),
                           CAST(? AS TIMESTAMP), CAST(? AS VARCHAR), CAST(? AS TIMESTAMP), CAST(? AS TIMESTAMP)))
                        s(id, mid, consumer, claimed, token, created, updated)
                    ON (t.message_id = s.mid AND t.consumer_name = s.consumer)
                    WHEN NOT MATCHED THEN INSERT
                        (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
                    VALUES (s.id, s.mid, s.consumer, 'PROCESSING', s.claimed, s.token, s.created, s.updated)
                    """;
        };
    }

    @Override
    public InboxClaim claim(String messageId, String consumerName, Instant now, Duration leaseDuration) {
        return access.execute(sql -> {
            String token = UUID.randomUUID().toString();
            String id = UUID.randomUUID().toString();
            sql.write(insertIfAbsent(sql.dialect()), id, messageId, consumerName, now, token, now, now);
            // MySQL may report one affected row for a duplicate. Verify ownership by identity.
            record Ownership(String id, String status, @Nullable String token) {}
            var rows = sql.query("""
                    SELECT id, status, claim_token FROM jfoundry_inbox_message
                     WHERE message_id = ? AND consumer_name = ?
                    """ + sql.dialect().forUpdate(), row -> new Ownership(row.getString(1), row.getString(2), row.getString(3)),
                    messageId, consumerName);
            if (rows.isEmpty()) throw new IllegalStateException("Inbox claim missing after insert");
            var row = rows.getFirst();
            if (id.equals(row.id()) && token.equals(row.token())) return InboxClaim.fresh(token);
            if ("PROCESSED".equals(row.status())) return InboxClaim.duplicate();
            String update = """
                    UPDATE jfoundry_inbox_message
                       SET status = 'PROCESSING', claimed_at = ?, claim_token = ?, updated_at = ?, error_message = NULL
                     WHERE message_id = ? AND consumer_name = ?
                    """;
            if (sql.write(update + " AND status = 'FAILED'", now, token, now, messageId, consumerName) == 1) {
                return InboxClaim.claimed(token, InboxClaimSource.FAILED_RETRY);
            }
            if (sql.write(update + " AND status = 'PROCESSING' AND claimed_at < ?",
                    now, token, now, messageId, consumerName, now.minus(leaseDuration)) == 1) {
                return InboxClaim.claimed(token, InboxClaimSource.EXPIRED_LEASE);
            }
            return InboxClaim.inProgress();
        });
    }

    @Override
    public boolean markProcessed(String messageId, String consumerName, String claimToken, Instant now) {
        return access.execute(sql -> sql.write("""
                UPDATE jfoundry_inbox_message
                   SET status = 'PROCESSED', processed_at = ?, updated_at = ?, claimed_at = NULL,
                       claim_token = NULL, error_message = NULL
                 WHERE message_id = ? AND consumer_name = ? AND status = 'PROCESSING' AND claim_token = ?
                """, now, now, messageId, consumerName, claimToken) == 1);
    }

    @Override
    public boolean markFailed(String messageId, String consumerName, String claimToken,
                              @Nullable String errorMessage, Instant now) {
        return access.execute(sql -> sql.write("""
                UPDATE jfoundry_inbox_message
                   SET status = 'FAILED', updated_at = ?, claimed_at = NULL, claim_token = NULL, error_message = ?
                 WHERE message_id = ? AND consumer_name = ? AND status = 'PROCESSING' AND claim_token = ?
                """, now, errorMessage, messageId, consumerName, claimToken) == 1);
    }
}
