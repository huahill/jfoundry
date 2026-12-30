package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.ServiceLoader;

record InboxInsertSql(String dialectId, String template) implements InboxInsertStrategy {
    private static final String INSERT = """
            INSERT INTO %s
                (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
            VALUES (?, ?, ?, 'PROCESSING', ?, ?, ?, ?)
            """;

    @Override
    public void insertIfAbsent(JdbcStatements sql, String id, String messageId, String consumerName,
                               Instant now, String claimToken) throws SQLException {
        insertIfAbsent(sql, JdbcInboxMessageStore.DEFAULT_TABLE_NAME, id, messageId, consumerName, now, claimToken);
    }

    @Override
    public void insertIfAbsent(JdbcStatements sql, String tableName, String id, String messageId,
                               String consumerName, Instant now, String claimToken) throws SQLException {
        sql.write(template.formatted(tableName), id, messageId, consumerName, now, claimToken, now, now);
    }

    static InboxInsertStrategy[] discover() {
        var strategies = new ArrayList<InboxInsertStrategy>();
        strategies.add(new InboxInsertSql("mysql", INSERT + " ON DUPLICATE KEY UPDATE id = id"));
        strategies.add(new InboxInsertSql("postgresql", INSERT + " ON CONFLICT (consumer_name, message_id) DO NOTHING"));
        strategies.add(new H2InboxInsert());
        ServiceLoader.load(InboxInsertStrategy.class, InboxInsertStrategy.class.getClassLoader())
                .forEach(strategies::add);
        return strategies.toArray(InboxInsertStrategy[]::new);
    }
}
