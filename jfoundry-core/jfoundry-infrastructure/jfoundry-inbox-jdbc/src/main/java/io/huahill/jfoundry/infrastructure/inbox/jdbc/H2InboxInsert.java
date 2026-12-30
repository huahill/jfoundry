package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;

import java.sql.SQLException;
import java.time.Instant;

final class H2InboxInsert implements InboxInsertStrategy {
    private static final InboxInsertSql MERGE = new InboxInsertSql("h2", """
            MERGE INTO %s t
            USING (VALUES (CAST(? AS VARCHAR), CAST(? AS VARCHAR), CAST(? AS VARCHAR),
                   CAST(? AS TIMESTAMP), CAST(? AS VARCHAR), CAST(? AS TIMESTAMP), CAST(? AS TIMESTAMP)))
                s(id, mid, consumer, claimed, token, created, updated)
            ON (t.message_id = s.mid AND t.consumer_name = s.consumer)
            WHEN NOT MATCHED THEN INSERT
                (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
            VALUES (s.id, s.mid, s.consumer, 'PROCESSING', s.claimed, s.token, s.created, s.updated)
            """);

    @Override
    public String dialectId() { return MERGE.dialectId(); }

    @Override
    public void insertIfAbsent(JdbcStatements sql, String id, String messageId, String consumerName,
                               Instant now, String claimToken) throws SQLException {
        insertIfAbsent(sql, JdbcInboxMessageStore.DEFAULT_TABLE_NAME, id, messageId, consumerName, now, claimToken);
    }

    @Override
    public void insertIfAbsent(JdbcStatements sql, String tableName, String id, String messageId,
                               String consumerName, Instant now, String claimToken) throws SQLException {
        try {
            MERGE.insertIfAbsent(sql, tableName, id, messageId, consumerName, now, claimToken);
        } catch (SQLException failure) {
            // H2 can evaluate WHEN NOT MATCHED before the concurrent winner commits. Re-evaluate
            // once with the same identity. An unrelated unique constraint must still fail.
            if (!"23505".equals(failure.getSQLState())) throw failure;
            MERGE.insertIfAbsent(sql, tableName, id, messageId, consumerName, now, claimToken);
        }
    }
}
