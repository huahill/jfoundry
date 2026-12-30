package io.huahill.jfoundry.infrastructure.jdbc;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class JdbcDialectTest {
    record Custom(String id, String catalog) implements JdbcDialect {
        public boolean supports(DatabaseMetaData metadata) throws SQLException {
            return catalog.equals(metadata.getConnection().getCatalog());
        }

        public JdbcQuery limit(JdbcQuery query, int rows) {
            return new JdbcQuery(query.sql().replace("SELECT ", "SELECT TOP (?) "),
                    List.of(rows, query.parameters().getFirst()));
        }

        public String selectForUpdate(String columns, String table, String predicate) {
            return "SELECT " + columns + " FROM " + table + " WITH (UPDLOCK) WHERE " + predicate;
        }
    }

    @Test
    void usesTheRoutedConnectionAndBindsTheLimitAtTheDialectPosition() throws Exception {
        try (var one = DriverManager.getConnection("jdbc:h2:mem:first");
             var two = DriverManager.getConnection("jdbc:h2:mem:second")) {
            var routing = new JdbcConnectionAccess() {
                Connection current = one;
                public <T> T connected(Function<Connection, T> action) { return action.apply(current); }
            };
            var access = routing.withDialects(new JdbcDialectResolver(
                    new Custom("first", one.getCatalog()), new Custom("second", two.getCatalog())));
            assertEquals("first", access.execute(sql -> sql.dialect().id()));
            routing.current = two;
            access.execute(sql -> {
                assertEquals("second", sql.dialect().id());
                assertEquals(List.of(8, 9), sql.queryLimited(
                        "SELECT X FROM SYSTEM_RANGE(1, 10) WHERE X > ? ORDER BY X", 2, r -> r.getInt(1), 7));
                return null;
            });
            assertFalse(two.isClosed());
        }
    }

    @Test
    void rejectsMissingConflictingAndDuplicateRegistrations() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:resolver")) {
            var a = new Custom("a", connection.getCatalog());
            var b = new Custom("b", connection.getCatalog());
            assertThrows(IllegalArgumentException.class, () -> new JdbcDialectResolver(a, a));
            assertThrows(IllegalStateException.class, () -> new JdbcDialectResolver(a, b).resolve(connection.getMetaData()));
            assertThrows(IllegalArgumentException.class, () -> new JdbcDialectResolver().resolve(connection.getMetaData()));
        }
    }

    @Test
    void defaultDialectPreservesNullParametersAndRejectsInvalidLimits() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:defaults")) {
            JdbcConnectionAccess.borrowed(connection).execute(sql -> {
                assertEquals("h2", sql.dialect().id());
                var query = new JdbcQuery("SELECT ?", Arrays.asList((Object) null));
                assertEquals(Arrays.asList(null, 1), sql.dialect().limit(query, 1).parameters());
                assertThrows(IllegalArgumentException.class, () ->
                        sql.queryLimited("SELECT 1", 0, r -> r.getInt(1)));
                assertEquals("SELECT id FROM t WHERE id = ? FOR UPDATE",
                        sql.dialect().selectForUpdateSkipLocked("id", "t", "id = ?"));
                assertEquals("SELECT 1 LIMIT ?",
                        sql.dialect().limitForUpdateSkipLocked(new JdbcQuery("SELECT 1", List.of()), 5).sql());
                return null;
            });
        }
    }

    @Test
    void mysqlAndPostgresqlDialectsSupportSkipLocked() throws Exception {
        for (var product : List.of("MySQL", "PostgreSQL")) {
            var meta = (DatabaseMetaData) java.lang.reflect.Proxy.newProxyInstance(
                    DatabaseMetaData.class.getClassLoader(),
                    new Class<?>[] {DatabaseMetaData.class},
                    (proxy, method, args) -> "getDatabaseProductName".equals(method.getName()) ? product : null);
            var dialect = JdbcDialectResolver.defaults().resolve(meta);
            assertEquals("SELECT * FROM workflow WHERE id = ? FOR UPDATE SKIP LOCKED",
                    dialect.selectForUpdateSkipLocked("*", "workflow", "id = ?"));
            var limited = dialect.limitForUpdateSkipLocked(
                    new JdbcQuery("SELECT id FROM outbox ORDER BY id", List.of()), 10);
            assertEquals("SELECT id FROM outbox ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED", limited.sql());
            assertEquals(List.of(10), limited.parameters());
        }
    }
}
