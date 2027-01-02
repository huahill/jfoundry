package io.huahill.jfoundry.testing.jdbc;

import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public final class JdbcTransactionContract {
    private JdbcTransactionContract() {}

    public static void verify(JdbcFixture db) throws SQLException {
        try (var c = db.open()) {
            c.setAutoCommit(false);
            var access = db.access(c);
            var store = new JdbcOutboxMessageStore(access);
            for (boolean commit : List.of(false, true)) {
                try (var statement = c.createStatement()) {
                    statement.executeUpdate("INSERT INTO jfoundry_tck_probe (id) VALUES (10)");
                }
                store.append(OutboxMessage.newPending("tx", "topic", null, "Event", "{}", Instant.now()));
                if (commit) c.commit();
                else c.rollback();
                try (var other = db.open()) {
                    var observer = db.access(other);
                    assertEquals(commit, !new JdbcOutboxMessageStore(observer).deliveries(List.of("tx")).isEmpty());
                    assertEquals(commit, observer.execute(sql -> !sql.query(
                            "SELECT id FROM jfoundry_tck_probe WHERE id = 10", row -> row.getInt(1)).isEmpty()));
                }
            }
            access.execute(sql -> sql.write("DELETE FROM jfoundry_outbox_message WHERE event_id = ?", "tx"));
            c.commit();
        }
    }
}
