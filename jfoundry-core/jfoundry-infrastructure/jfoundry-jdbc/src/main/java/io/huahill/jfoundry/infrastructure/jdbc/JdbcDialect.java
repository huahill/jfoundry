package io.huahill.jfoundry.infrastructure.jdbc;

import java.sql.DatabaseMetaData;
import java.sql.SQLException;

/// Stateless SQL operations shared by the stores. Implementations must be thread safe.
public interface JdbcDialect {
    /// Stable key shared with optional storage strategies.
    String id();

    boolean supports(DatabaseMetaData metadata) throws SQLException;

    /// Limit an ordered query, retaining parameters in the order required by the resulting SQL.
    JdbcQuery limit(JdbcQuery query, int rows);

    /// Limit an ordered query and lock matched rows while skipping rows locked by other sessions when supported.
    /// Dialects without skip-locked support fall back to {@link #limit(JdbcQuery, int)}.
    default JdbcQuery limitForUpdateSkipLocked(JdbcQuery query, int rows) {
        return limit(query, rows);
    }

    /// Render a single-table write lock. All three fragments are trusted SQL, never user values.
    /// Preserve the predicate's parameter order.
    String selectForUpdate(String columns, String table, String predicate);

    /// Render a single-table write lock that skips already locked rows when supported.
    /// Dialects without skip-locked support fall back to {@link #selectForUpdate(String, String, String)}.
    default String selectForUpdateSkipLocked(String columns, String table, String predicate) {
        return selectForUpdate(columns, table, predicate);
    }
}
