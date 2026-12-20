package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialect;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialectResolver;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcQuery;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcStatements;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

public class InboxSpiTest {
    public static final class TestDialect implements JdbcDialect {
        public String id() { return "sample"; }

        public boolean supports(DatabaseMetaData metadata) throws SQLException {
            return "Sample".equals(metadata.getDatabaseProductName());
        }

        public JdbcQuery limit(JdbcQuery query, int rows) { throw new AssertionError(); }

        public String selectForUpdate(String columns, String table, String predicate) {
            return "SELECT " + columns + " FROM " + table + " WHERE " + predicate + " FOR UPDATE";
        }
    }

    public static final class TestInsert implements InboxInsertStrategy {
        public String dialectId() { return "sample"; }

        public void insertIfAbsent(JdbcStatements sql, String id, String messageId, String consumerName,
                                   Instant now, String claimToken) throws SQLException {
            sql.write("""
                    INSERT INTO jfoundry_inbox_message
                    (id, message_id, consumer_name, status, claimed_at, claim_token, created_at, updated_at)
                    VALUES (?, ?, ?, 'PROCESSING', ?, ?, ?, ?)
                    """, id, messageId, consumerName, now, claimToken, now, now);
        }
    }

    @Test
    void discoversBothServicesForTheActualConnection() throws Exception {
        var metadata = (DatabaseMetaData) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{DatabaseMetaData.class}, (proxy, method, args) -> {
                    if (method.getName().equals("getDatabaseProductName")) return "Sample";
                    throw new AssertionError(method);
                });
        assertEquals("sample", JdbcDialectResolver.defaults().resolve(metadata).id());
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:spi");
             var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE jfoundry_inbox_message (
                        id VARCHAR PRIMARY KEY, message_id VARCHAR, consumer_name VARCHAR, status VARCHAR,
                        claimed_at TIMESTAMP, claim_token VARCHAR, created_at TIMESTAMP, updated_at TIMESTAMP)
                    """);
            connection.setAutoCommit(false);
            var routed = (java.sql.Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{java.sql.Connection.class}, (proxy, method, args) ->
                            method.getName().equals("getMetaData") ? metadata : method.invoke(connection, args));
            var access = JdbcConnectionAccess.borrowed(routed);
            var sample = new JdbcInboxMessageStore(access);
            assertTrue(sample.claim("m", "consumer", Instant.now(), Duration.ofSeconds(5)).acquired());
            var missing = new JdbcInboxMessageStore(access, new InboxInsertStrategy[0]);
            assertThrows(IllegalStateException.class, () ->
                    missing.claim("another", "consumer", Instant.now(), Duration.ofSeconds(5)));
            assertThrows(IllegalArgumentException.class, () ->
                    new JdbcInboxMessageStore(access, new TestInsert(), new TestInsert()));
            connection.rollback();
        }
    }
}
