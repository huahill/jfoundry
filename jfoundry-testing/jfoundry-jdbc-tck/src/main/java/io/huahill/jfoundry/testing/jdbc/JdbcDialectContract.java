package io.huahill.jfoundry.testing.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialectResolver;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

public final class JdbcDialectContract {
    private JdbcDialectContract() {}

    /// Reuse one routing entry point across two real products and switch back.
    public static void verifyRouting(JdbcDialectResolver resolver, JdbcFixture first, String firstId,
                                     JdbcFixture second, String secondId)
            throws SQLException {
        try (var left = first.open(); var right = second.open()) {
            var routing = new JdbcConnectionAccess() {
                Connection current = left;

                @Override
                public JdbcDialectResolver dialects() { return resolver; }

                @Override
                public <T> T connected(Function<Connection, T> action) { return action.apply(current); }
            };
            assertEquals(firstId, routing.execute(sql -> sql.dialect().id()));
            routing.current = right;
            assertEquals(secondId, routing.execute(sql -> sql.dialect().id()));
            routing.current = left;
            assertEquals(firstId, routing.execute(sql -> sql.dialect().id()));
        }
    }

    public static void verify(JdbcFixture db, String expectedId) throws SQLException {
        try (var c = db.open()) {
            c.setAutoCommit(false);
            try {
                db.access(c).execute(sql -> {
                    assertEquals(expectedId, sql.dialect().id());
                    for (int id : List.of(3, 1, 4, 2)) sql.write("INSERT INTO jfoundry_tck_probe (id) VALUES (?)", id);
                    assertEquals(List.of(2, 3), sql.queryLimited(
                            "SELECT id FROM jfoundry_tck_probe WHERE id > ? AND id < ? ORDER BY id",
                            2, row -> row.getInt(1), 1, 5));
                    return null;
                });
            } finally {
                c.rollback();
            }
        }
    }
}
