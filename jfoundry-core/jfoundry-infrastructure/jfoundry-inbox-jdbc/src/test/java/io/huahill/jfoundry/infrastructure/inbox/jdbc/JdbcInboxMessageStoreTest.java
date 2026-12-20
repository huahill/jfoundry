package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.application.inbox.*;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JdbcInboxMessageStoreTest {
    private Connection connection;
    private JdbcInboxMessageStore store;

    @BeforeEach
    void open() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        try (var script = getClass().getResourceAsStream("/jfoundry/sql/inbox/common/create_inbox_message.sql");
             var statement = connection.createStatement()) {
            String ddl = new String(script.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "");
            for (String sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql);
        }
        connection.setAutoCommit(false);
        store = new JdbcInboxMessageStore(JdbcConnectionAccess.borrowed(connection));
    }

    @AfterEach
    void close() throws Exception {
        connection.close();
    }

    @Test
    void strictLeaseCutoffStaleTokensAndRetry() {
        var lease = Duration.ofSeconds(10);
        var now = Instant.parse("2025-02-03T04:05:06Z");
        var first = store.claim("m", "a", now, lease);
        assertEquals(InboxClaimSource.FRESH, first.source());
        assertTrue(store.claim("m", "b", now, lease).acquired());
        assertEquals(InboxClaim.inProgress(), store.claim("m", "a", now.plus(lease), lease));
        var later = now.plusSeconds(11);
        var second = store.claim("m", "a", later, lease);
        assertEquals(InboxClaimSource.EXPIRED_LEASE, second.source());
        assertFalse(store.markProcessed("m", "a", first.claimToken(), later));
        assertFalse(store.markFailed("m", "a", first.claimToken(), null, later));
        assertTrue(store.markFailed("m", "a", second.claimToken(), null, later));
        var retry = store.claim("m", "a", later, lease);
        assertEquals(InboxClaimSource.FAILED_RETRY, retry.source());
        assertNotEquals(second.claimToken(), retry.claimToken());
        assertTrue(store.markProcessed("m", "a", retry.claimToken(), later));
        assertEquals(InboxClaim.duplicate(), store.claim("m", "a", later, lease));
    }

    @Test
    void rollbackReleasesNewClaim() throws Exception {
        var lease = Duration.ofSeconds(5);
        store.claim("event", "a", Instant.EPOCH, lease);
        connection.rollback();
        assertEquals(InboxClaimSource.FRESH, store.claim("event", "a", Instant.EPOCH, lease).source());
    }

    @Test
    void unrelatedPrimaryKeyViolationIsNotAClaimConflict() {
        var strategy = new H2InboxInsert();
        var now = Instant.now();
        JdbcConnectionAccess.borrowed(connection).execute(sql -> {
            strategy.insertIfAbsent(sql, "same-id", "first", "consumer", now, "owner");
            var failure = assertThrows(SQLException.class, () ->
                    strategy.insertIfAbsent(sql, "same-id", "other", "consumer", now, "contender"));
            assertEquals("23505", failure.getSQLState());
            return null;
        });
    }
}
