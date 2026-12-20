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

    /// Render a single-table write lock. All three fragments are trusted SQL, never user values.
    /// Preserve the predicate's parameter order.
    String selectForUpdate(String columns, String table, String predicate);
}
