package io.huahill.jfoundry.testing.jdbc;

import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;

import java.sql.Connection;
import java.sql.SQLException;

/// Supply independent connections to an isolated, freshly migrated test database.
/// Contracts commit test rows. The caller owns provisioning and teardown.
@FunctionalInterface
public interface JdbcFixture {
    Connection open() throws SQLException;

    default JdbcConnectionAccess access(Connection connection) {
        return JdbcConnectionAccess.borrowed(connection);
    }

    default JdbcInboxMessageStore inbox(Connection connection) {
        return new JdbcInboxMessageStore(access(connection));
    }

    /// Requires the standard framework table names and a dedicated jfoundry_tck_probe(id INTEGER PRIMARY KEY).
    default void verifyAll(String expectedDialectId) throws Exception {
        JdbcDialectContract.verify(this, expectedDialectId);
        JdbcTransactionContract.verify(this);
        JdbcLockContract.verify(this);
        WorkflowStoreContract.verify(this);
        InboxStoreContract.verify(this);
        OutboxStoreContract.verify(this);
    }
}
