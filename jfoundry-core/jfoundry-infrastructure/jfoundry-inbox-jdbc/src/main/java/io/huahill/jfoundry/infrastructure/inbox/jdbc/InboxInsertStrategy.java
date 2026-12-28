package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;

import java.sql.SQLException;
import java.time.Instant;

/// Stateless Inbox-specific extension, selected by the current JDBC dialect id.
public interface InboxInsertStrategy {
    String dialectId();

    /// Insert a PROCESSING row on the supplied transaction. Preserve the entire existing row on a
    /// duplicate (consumer_name, message_id) pair and propagate unrelated failures.
    void insertIfAbsent(JdbcStatements sql, String id, String messageId, String consumerName,
                        Instant now, String claimToken) throws SQLException;

    /// Insert a PROCESSING row into the resolved Inbox table. Custom strategies supporting non-default
    /// table prefixes should override this method.
    default void insertIfAbsent(JdbcStatements sql, String tableName, String id, String messageId,
                                String consumerName, Instant now, String claimToken) throws SQLException {
        if (!JdbcInboxMessageStore.DEFAULT_TABLE_NAME.equals(tableName)) {
            throw new UnsupportedOperationException(
                    "InboxInsertStrategy for dialect " + dialectId()
                            + " does not support custom table prefix (resolved table: " + tableName + ")");
        }
        insertIfAbsent(sql, id, messageId, consumerName, now, claimToken);
    }
}
