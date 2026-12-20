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
}
