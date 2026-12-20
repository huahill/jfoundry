package io.huahill.jfoundry.testing.jdbc;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

public final class JdbcLockContract {
    private JdbcLockContract() {}

    public static void verify(JdbcFixture db) throws Exception {
        try (var owner = db.open(); var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            owner.setAutoCommit(false);
            var access = db.access(owner);
            access.execute(sql -> sql.write("INSERT INTO jfoundry_tck_probe (id) VALUES (20)"));
            owner.commit();
            var ready = new CountDownLatch(1);
            var locked = access.execute(sql -> sql.query(
                    sql.dialect().selectForUpdate("id", "jfoundry_tck_probe", "id = ?"), row -> row.getInt(1), 20));
            assertEquals(List.of(20), locked);
            var competing = executor.submit(() -> {
                try (var other = db.open(); var statement = other.createStatement()) {
                    other.setAutoCommit(false);
                    statement.setQueryTimeout(10);
                    ready.countDown();
                    int count = statement.executeUpdate("DELETE FROM jfoundry_tck_probe WHERE id = 20");
                    other.commit();
                    return count;
                }
            });
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> competing.get(200, TimeUnit.MILLISECONDS));
            } finally {
                owner.rollback();
            }
            assertEquals(1, competing.get(10, TimeUnit.SECONDS));
        }
    }
}
