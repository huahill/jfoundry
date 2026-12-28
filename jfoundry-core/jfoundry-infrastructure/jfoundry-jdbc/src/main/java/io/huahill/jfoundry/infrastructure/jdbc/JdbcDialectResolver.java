package io.huahill.jfoundry.infrastructure.jdbc;

import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.ServiceLoader;

/// Caches registrations only. A routing data source may return a different product on every call.
public final class JdbcDialectResolver {
    private final List<JdbcDialect> dialects;

    /// Use exactly the supplied dialects, without service discovery.
    public JdbcDialectResolver(JdbcDialect... dialects) {
        this.dialects = List.of(dialects);
        var ids = new HashSet<String>();
        for (var dialect : dialects) {
            if (dialect.id().isBlank() || !ids.add(dialect.id())) {
                throw new IllegalArgumentException("Blank or duplicate JDBC dialect id: " + dialect.id());
            }
        }
    }

    private static final class Defaults {
        static final JdbcDialectResolver INSTANCE = discover();
    }

    public static JdbcDialectResolver defaults() {
        return Defaults.INSTANCE;
    }

    private static JdbcDialectResolver discover() {
        var dialects = new ArrayList<JdbcDialect>();
        dialects.add(new BuiltIn("mysql", "MySQL"));
        dialects.add(new BuiltIn("postgresql", "PostgreSQL"));
        dialects.add(new BuiltIn("h2", "H2"));
        ServiceLoader.load(JdbcDialect.class, JdbcDialect.class.getClassLoader()).forEach(dialects::add);
        return new JdbcDialectResolver(dialects.toArray(JdbcDialect[]::new));
    }

    public JdbcDialect resolve(DatabaseMetaData metadata) throws SQLException {
        JdbcDialect match = null;
        for (var dialect : dialects) {
            if (!dialect.supports(metadata)) continue;
            if (match != null) {
                throw new IllegalStateException("Ambiguous JDBC dialects for " + metadata.getDatabaseProductName()
                        + ": " + match.id() + ", " + dialect.id());
            }
            match = dialect;
        }
        if (match == null) {
            throw new IllegalArgumentException("Unsupported JDBC database product: " + metadata.getDatabaseProductName()
                    + ". Register a JdbcDialect for this database.");
        }
        return match;
    }

    // The three supported products share both forms. Inbox conflict handling lives in the Inbox store.
    private record BuiltIn(String id, String product) implements JdbcDialect {
        @Override
        public boolean supports(DatabaseMetaData metadata) throws SQLException {
            return product.equals(metadata.getDatabaseProductName());
        }

        @Override
        public JdbcQuery limit(JdbcQuery query, int rows) {
            var bindings = new ArrayList<>(query.parameters());
            bindings.add(rows);
            return new JdbcQuery(query.sql() + " LIMIT ?", bindings);
        }

        @Override
        public JdbcQuery limitForUpdateSkipLocked(JdbcQuery query, int rows) {
            var limited = limit(query, rows);
            if ("mysql".equals(id) || "postgresql".equals(id)) {
                return new JdbcQuery(limited.sql() + " FOR UPDATE SKIP LOCKED", limited.parameters());
            }
            return limited;
        }

        @Override
        public String selectForUpdate(String columns, String table, String predicate) {
            return "SELECT " + columns + " FROM " + table + " WHERE " + predicate + " FOR UPDATE";
        }

        @Override
        public String selectForUpdateSkipLocked(String columns, String table, String predicate) {
            String base = selectForUpdate(columns, table, predicate);
            if ("mysql".equals(id) || "postgresql".equals(id)) {
                return base + " SKIP LOCKED";
            }
            return base;
        }
    }
}
