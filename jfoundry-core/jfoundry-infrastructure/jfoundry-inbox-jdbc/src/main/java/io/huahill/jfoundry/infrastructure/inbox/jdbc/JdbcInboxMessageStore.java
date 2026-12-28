package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.application.inbox.InboxClaim;
import io.huahill.jfoundry.application.inbox.InboxClaimSource;
import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.domain.identifier.UuidV7;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class JdbcInboxMessageStore implements InboxMessageStore {
    private final JdbcConnectionAccess access;
    private final Map<String, InboxInsertStrategy> strategies;

    public JdbcInboxMessageStore(JdbcConnectionAccess access) {
        this(access, InboxInsertSql.discover());
    }

    /// Use only the supplied Inbox strategies, without service discovery.
    public JdbcInboxMessageStore(JdbcConnectionAccess access, InboxInsertStrategy... strategies) {
        this.access = access;
        var byId = new HashMap<String, InboxInsertStrategy>();
        for (var strategy : strategies) {
            String id = strategy.dialectId();
            if (id.isBlank() || byId.putIfAbsent(id, strategy) != null) {
                throw new IllegalArgumentException("Blank or duplicate Inbox dialect id: " + id);
            }
        }
        this.strategies = Map.copyOf(byId);
    }

    @Override
    public InboxClaim claim(String messageId, String consumerName, Instant now, Duration leaseDuration) {
        return access.execute(sql -> {
            String token = UUID.randomUUID().toString();
            String id = UuidV7.generateString();
            var strategy = strategies.get(sql.dialect().id());
            if (strategy == null) {
                throw new IllegalStateException("Missing InboxInsertStrategy for " + sql.dialect().id());
            }
            strategy.insertIfAbsent(sql, id, messageId, consumerName, now, token);
            // MySQL may report one affected row for a duplicate. Verify ownership by identity.
            record Ownership(String id, String status, @Nullable String token) {}
            String select = sql.dialect().selectForUpdate("id, status, claim_token", "jfoundry_inbox_message",
                    "message_id = ? AND consumer_name = ?");
            var rows = sql.query(select, row -> new Ownership(row.getString(1), row.getString(2), row.getString(3)),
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
