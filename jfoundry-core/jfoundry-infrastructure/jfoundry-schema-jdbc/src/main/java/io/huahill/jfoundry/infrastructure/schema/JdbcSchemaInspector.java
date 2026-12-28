package io.huahill.jfoundry.infrastructure.schema;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialect;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialectResolver;
import org.jspecify.annotations.Nullable;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/// Read-only JDBC schema inspector using JDBC metadata plus dialect-specific system catalogs
/// ({@code pg_catalog} on PostgreSQL, {@code information_schema} on MySQL).
///
/// Guarantees:
/// - Performs zero DDL or DML writes.
/// - Never infers object absence from missing metadata privileges, connection errors, or ambiguous
///   or non-existent namespaces.
/// - Evaluates index equivalence by table, ordered columns, uniqueness, index type, filter predicate,
///   expression usage, column prefix truncation, and valid/visible state.
public final class JdbcSchemaInspector {

    public JdbcSchemaInspector() {
    }

    /// Inspects the target using a {@link DataSource} (borrows and closes a read-only connection).
    public SchemaReport inspect(DataSource dataSource, SchemaTarget target, SchemaDefinition definition) {
        Objects.requireNonNull(dataSource, "dataSource must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        try (Connection connection = dataSource.getConnection()) {
            return inspect(connection, target, definition);
        } catch (SQLException failure) {
            return incompleteReport(target, definition, null, null, -1,
                    "Failed to acquire database connection for schema inspection: " + sanitizeSqlError(failure));
        }
    }

    /// Inspects the target through {@link JdbcConnectionAccess}.
    public SchemaReport inspect(JdbcConnectionAccess access, SchemaTarget target, SchemaDefinition definition) {
        Objects.requireNonNull(access, "access must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        try {
            return access.connected(connection -> inspect(connection, target, definition));
        } catch (RuntimeException failure) {
            return incompleteReport(target, definition, null, null, -1,
                    "Failed to inspect schema through JDBC connection access: " + sanitizeMessage(failure));
        }
    }

    /// Inspects the target on an already-open {@link Connection} without executing any write statements.
    public SchemaReport inspect(Connection connection, SchemaTarget target, SchemaDefinition definition) {
        Objects.requireNonNull(connection, "connection must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(definition, "definition must not be null");

        String dialectId = null;
        String databaseVersion = null;
        int majorVersion = -1;
        try {
            DatabaseMetaData meta = connection.getMetaData();
            JdbcDialect dialect = JdbcDialectResolver.defaults().resolve(meta);
            dialectId = dialect.id();
            databaseVersion = meta.getDatabaseProductVersion();
            majorVersion = meta.getDatabaseMajorVersion();

            Namespace namespace = resolveAndVerifyNamespace(connection, meta, dialectId, target);
            if (!namespace.valid()) {
                return incompleteReport(target, definition, dialectId, databaseVersion, majorVersion,
                        namespace.error());
            }

            CatalogSnapshot snapshot = loadCatalogSnapshot(connection, meta, dialectId, namespace, target, definition);
            return evaluateFindings(target, definition, dialectId, databaseVersion, majorVersion, snapshot);
        } catch (SQLException failure) {
            return incompleteReport(target, definition, dialectId, databaseVersion, majorVersion,
                    "Read-only schema inspection failed (" + failure.getSQLState() + "): " + sanitizeSqlError(failure));
        }
    }

    private SchemaReport evaluateFindings(SchemaTarget target,
                                          SchemaDefinition definition,
                                          String dialectId,
                                          @Nullable String databaseVersion,
                                          int majorVersion,
                                          CatalogSnapshot snapshot) {
        var stepById = new LinkedHashMap<String, MigrationStep>();
        for (MigrationStep step : definition.steps()) {
            stepById.put(step.id(), step);
        }

        var findings = new ArrayList<RequirementFinding>(definition.requirements().size());
        boolean anyUnknown = false;

        for (SchemaRequirement req : definition.requirements()) {
            String remediation = resolveRemediationScript(req, stepById, dialectId);
            RequirementFinding finding = evaluateRequirement(req, target, snapshot, remediation);
            if (finding.status() == RequirementStatus.UNKNOWN) {
                anyUnknown = true;
            }
            findings.add(finding);
        }

        InspectionStatus status = anyUnknown ? InspectionStatus.INCOMPLETE : InspectionStatus.INSPECTED;
        return new SchemaReport(
                target,
                definition.capability(),
                dialectId,
                databaseVersion,
                majorVersion,
                status,
                findings,
                List.of(),
                false);
    }

    private RequirementFinding evaluateRequirement(SchemaRequirement req,
                                                   SchemaTarget target,
                                                   CatalogSnapshot snapshot,
                                                   @Nullable String remediationScript) {
        String physicalTable = target.resolveTable(req.objectSpec().logicalTable());
        String tableKey = normalize(physicalTable);
        TableSnapshot table = snapshot.tables().get(tableKey);

        return switch (req.objectSpec()) {
            case SchemaObjectSpec.TableSpec ignored -> {
                if (table != null) {
                    yield RequirementFinding.satisfied(req, table.physicalName(),
                            "Table " + table.physicalName() + " exists.");
                }
                yield RequirementFinding.missing(req,
                        "Table " + physicalTable + " is missing.",
                        remediationScript,
                        "Install or migrate the " + req.capability() + " schema to create " + physicalTable + ".");
            }
            case SchemaObjectSpec.ColumnSpec colSpec -> {
                if (table == null) {
                    yield RequirementFinding.missing(req,
                            "Column " + physicalTable + "." + colSpec.columnName()
                                    + " is missing because table " + physicalTable + " does not exist.",
                            remediationScript,
                            "Create table " + physicalTable + " before verifying columns.");
                }
                ColumnSnapshot col = table.columns().get(normalize(colSpec.columnName()));
                if (col == null) {
                    yield RequirementFinding.missing(req,
                            "Column " + table.physicalName() + "." + colSpec.columnName() + " is missing.",
                            remediationScript,
                            "Add column " + colSpec.columnName() + " to " + table.physicalName() + ".");
                }
                if (colSpec.mustBeNotNull() && col.nullable()) {
                    yield RequirementFinding.conflict(req, table.physicalName() + "." + col.physicalName(),
                            "Column " + table.physicalName() + "." + col.physicalName()
                                    + " allows NULL but contract requires NOT NULL.",
                            "Review existing NULL rows and tighten column nullability via DBA migration.");
                }
                yield RequirementFinding.satisfied(req, table.physicalName() + "." + col.physicalName(),
                        "Column " + table.physicalName() + "." + col.physicalName() + " is present.");
            }
            case SchemaObjectSpec.PrimaryKeySpec pkSpec -> {
                if (table == null) {
                    yield RequirementFinding.missing(req,
                            "Primary key on " + physicalTable + " is missing because table does not exist.",
                            remediationScript,
                            "Create table " + physicalTable + ".");
                }
                List<String> expectedCols = normalizeAll(pkSpec.columns());
                if (table.primaryKeyColumns().isEmpty()) {
                    yield RequirementFinding.missing(req,
                            "Primary key " + expectedCols + " is missing on " + table.physicalName() + ".",
                            remediationScript,
                            "Add primary key " + expectedCols + " on " + table.physicalName() + ".");
                }
                if (!table.primaryKeyColumns().equals(expectedCols)) {
                    yield RequirementFinding.conflict(req, table.physicalName(),
                            "Primary key on " + table.physicalName() + " is " + table.primaryKeyColumns()
                                    + " instead of expected " + expectedCols + ".",
                            "Reconcile primary key definition manually before starting.");
                }
                yield RequirementFinding.satisfied(req, table.physicalName(),
                        "Primary key " + expectedCols + " is present on " + table.physicalName() + ".");
            }
            case SchemaObjectSpec.UniqueConstraintSpec uniqueSpec ->
                    evaluateUniqueConstraint(req, target, physicalTable, table, uniqueSpec, remediationScript);
            case SchemaObjectSpec.IndexSpec indexSpec ->
                    evaluateIndex(req, target, physicalTable, table, indexSpec, remediationScript);
        };
    }

    private RequirementFinding evaluateUniqueConstraint(SchemaRequirement req,
                                                        SchemaTarget target,
                                                        String physicalTable,
                                                        @Nullable TableSnapshot table,
                                                        SchemaObjectSpec.UniqueConstraintSpec spec,
                                                        @Nullable String remediationScript) {
        if (table == null) {
            yieldMissing:
            return RequirementFinding.missing(req,
                    "Unique constraint on " + physicalTable + " " + spec.columns()
                            + " is missing because table does not exist.",
                    remediationScript,
                    "Create table " + physicalTable + " with the required unique constraint.");
        }
        Set<String> expectedSet = Set.copyOf(normalizeAll(spec.columns()));
        String preferredPhysical = spec.preferredName() != null
                ? SqlScriptResources.resolveScopedName(spec.preferredName(), target.tablePrefix())
                : null;

        // First check preferred name if declared.
        if (preferredPhysical != null) {
            for (IndexSnapshot idx : table.indexes()) {
                if (idx.physicalName().equalsIgnoreCase(preferredPhysical)) {
                    if (!idx.valid()) {
                        return RequirementFinding.conflict(req, idx.physicalName(),
                                "Unique index/constraint " + idx.physicalName() + " on " + table.physicalName()
                                        + " is invalid/invisible.",
                                "Drop and recreate " + idx.physicalName() + " manually after checking duplicates.");
                    }
                    if (isEquivalentUnique(idx, expectedSet)) {
                        return RequirementFinding.satisfied(req, idx.physicalName(),
                                "Unique constraint " + idx.physicalName() + " satisfies " + spec.columns() + ".");
                    }
                    return RequirementFinding.conflict(req, idx.physicalName(),
                            "Object " + idx.physicalName() + " on " + table.physicalName()
                                    + " does not match required unique columns " + spec.columns()
                                    + " (found unique=" + idx.unique() + ", columns=" + idx.columns()
                                    + ", partial=" + (idx.filterExpression() != null) + ").",
                            "Inspect and resolve conflicting constraint/index " + idx.physicalName() + " manually.");
                }
            }
        }

        // Check any equivalent valid unique index/constraint on the table.
        IndexSnapshot invalidMatch = null;
        for (IndexSnapshot idx : table.indexes()) {
            if (idx.unique() && !idx.expressionBased() && !idx.hasPrefixSubPart()
                    && idx.filterExpression() == null
                    && idx.columns().size() == expectedSet.size()
                    && Set.copyOf(idx.columns()).equals(expectedSet)) {
                if (idx.valid()) {
                    return RequirementFinding.satisfied(req, idx.physicalName(),
                            "Equivalent unique index/constraint " + idx.physicalName()
                                    + " satisfies " + spec.columns() + ".");
                }
                invalidMatch = idx;
            }
        }
        if (invalidMatch != null) {
            return RequirementFinding.conflict(req, invalidMatch.physicalName(),
                    "Unique index " + invalidMatch.physicalName() + " on " + table.physicalName()
                            + " covers " + spec.columns() + " but is invalid/invisible.",
                    "Drop invalid index " + invalidMatch.physicalName() + " and recreate via DBA process.");
        }
        return RequirementFinding.missing(req,
                "Unique constraint on " + table.physicalName() + " " + spec.columns() + " is missing.",
                remediationScript,
                "Verify there are no duplicate rows and create the required unique constraint on "
                        + table.physicalName() + " " + spec.columns() + ".");
    }

    private RequirementFinding evaluateIndex(SchemaRequirement req,
                                             SchemaTarget target,
                                             String physicalTable,
                                             @Nullable TableSnapshot table,
                                             SchemaObjectSpec.IndexSpec spec,
                                             @Nullable String remediationScript) {
        if (table == null) {
            return RequirementFinding.missing(req,
                    "Index on " + physicalTable + " " + spec.columns()
                            + " is missing because table does not exist.",
                    remediationScript,
                    "Create table " + physicalTable + " and its indexes.");
        }
        List<String> expectedCols = normalizeAll(spec.columns());
        String preferredPhysical = SqlScriptResources.resolveScopedName(spec.preferredName(), target.tablePrefix());

        // 1. Check same-name physical index first: never overwrite a conflicting or invalid same-name index.
        for (IndexSnapshot idx : table.indexes()) {
            if (idx.physicalName().equalsIgnoreCase(preferredPhysical)) {
                if (!idx.valid()) {
                    return RequirementFinding.conflict(req, idx.physicalName(),
                            "Index " + idx.physicalName() + " on " + table.physicalName()
                                    + " exists but is invalid or invisible (possible interrupted concurrent build).",
                            "Drop invalid index " + idx.physicalName() + " and rebuild it online.");
                }
                if (isEquivalentIndex(idx, spec, expectedCols)) {
                    return RequirementFinding.satisfied(req, idx.physicalName(),
                            "Index " + idx.physicalName() + " on " + table.physicalName()
                                    + " matches " + expectedCols + ".");
                }
                return RequirementFinding.conflict(req, idx.physicalName(),
                        "Index " + idx.physicalName() + " on " + table.physicalName()
                                + " has incompatible definition (columns=" + idx.columns()
                                + ", unique=" + idx.unique()
                                + ", type=" + idx.indexType()
                                + ", filter=" + idx.filterExpression()
                                + ", expression=" + idx.expressionBased()
                                + ", subPart=" + idx.hasPrefixSubPart() + ").",
                        "Inspect conflicting index " + idx.physicalName() + " manually; framework will not overwrite it.");
            }
        }

        // 2. Search for an equivalent differently-named valid index (or detect an invalid same-shape index).
        IndexSnapshot invalidCandidate = null;
        for (IndexSnapshot idx : table.indexes()) {
            if (isEquivalentStructure(idx, spec, expectedCols)) {
                if (idx.valid()) {
                    return RequirementFinding.satisfied(req, idx.physicalName(),
                            "Equivalent differently-named index " + idx.physicalName()
                                    + " on " + table.physicalName() + " matches " + expectedCols + ".");
                }
                invalidCandidate = idx;
            }
        }
        if (invalidCandidate != null) {
            return RequirementFinding.conflict(req, invalidCandidate.physicalName(),
                    "Index " + invalidCandidate.physicalName() + " on " + table.physicalName()
                            + " has matching columns " + expectedCols + " but is invalid/invisible.",
                    "Drop invalid index " + invalidCandidate.physicalName() + " and recreate online.");
        }

        return RequirementFinding.missing(req,
                "Index " + preferredPhysical + " on " + table.physicalName() + " " + expectedCols + " is missing.",
                remediationScript,
                "Apply " + (remediationScript != null ? remediationScript : "the capability migration script")
                        + " to create " + preferredPhysical + " online.");
    }

    private static boolean isEquivalentUnique(IndexSnapshot idx, Set<String> expectedSet) {
        return idx.valid()
                && idx.unique()
                && !idx.expressionBased()
                && !idx.hasPrefixSubPart()
                && idx.filterExpression() == null
                && idx.columns().size() == expectedSet.size()
                && Set.copyOf(idx.columns()).equals(expectedSet);
    }

    private static boolean isEquivalentIndex(IndexSnapshot idx,
                                             SchemaObjectSpec.IndexSpec spec,
                                             List<String> expectedCols) {
        return idx.valid() && isEquivalentStructure(idx, spec, expectedCols);
    }

    private static boolean isEquivalentStructure(IndexSnapshot idx,
                                                 SchemaObjectSpec.IndexSpec spec,
                                                 List<String> expectedCols) {
        if (idx.unique() != spec.unique()) {
            return false;
        }
        if (idx.expressionBased() != spec.expressionBased()) {
            return false;
        }
        if (idx.hasPrefixSubPart()) {
            return false;
        }
        if (!idx.columns().equals(expectedCols)) {
            return false;
        }
        String normalizedExpectedType = spec.indexType().toUpperCase(Locale.ROOT);
        String normalizedActualType = idx.indexType().toUpperCase(Locale.ROOT);
        if (!normalizedActualType.equals(normalizedExpectedType)) {
            return false;
        }
        String expectedFilter = normalizeFilter(spec.filterExpression());
        String actualFilter = normalizeFilter(idx.filterExpression());
        return Objects.equals(expectedFilter, actualFilter);
    }

    private static @Nullable String normalizeFilter(@Nullable String filter) {
        if (filter == null || filter.isBlank()) {
            return null;
        }
        return filter.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static @Nullable String resolveRemediationScript(SchemaRequirement req,
                                                             Map<String, MigrationStep> stepById,
                                                             String dialectId) {
        if (req.migrationStepId() == null) {
            return null;
        }
        MigrationStep step = stepById.get(req.migrationStepId());
        if (step == null) {
            return null;
        }
        return step.scriptFor(dialectId).map(DialectScript::resourcePath).orElse(null);
    }

    private Namespace resolveAndVerifyNamespace(Connection connection,
                                                DatabaseMetaData meta,
                                                String dialectId,
                                                SchemaTarget target) throws SQLException {
        if ("postgresql".equals(dialectId)) {
            String catalog = target.catalog() != null ? target.catalog() : connection.getCatalog();
            String schema = target.schema() != null ? target.schema() : connection.getSchema();
            if (schema == null || schema.isBlank()) {
                try (PreparedStatement ps = connection.prepareStatement("SELECT current_schema()");
                     ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        schema = rs.getString(1);
                    }
                }
            }
            if (schema == null || schema.isBlank()) {
                return Namespace.invalid("PostgreSQL target schema is ambiguous (search_path has no active schema).");
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT nspname, has_schema_privilege(current_user, oid, 'USAGE') "
                            + "FROM pg_catalog.pg_namespace WHERE nspname = ?")) {
                ps.setString(1, schema);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Namespace.invalid("PostgreSQL target schema does not exist: " + schema);
                    }
                    boolean hasUsage = rs.getBoolean(2);
                    if (!hasUsage) {
                        return Namespace.invalid(
                                "Current database user lacks USAGE privilege on PostgreSQL schema: " + schema);
                    }
                }
            }
            return Namespace.valid(catalog, schema);
        }

        if ("mysql".equals(dialectId)) {
            String database = target.catalog() != null
                    ? target.catalog()
                    : (target.schema() != null ? target.schema() : connection.getCatalog());
            if (database == null || database.isBlank()) {
                return Namespace.invalid("MySQL target database/catalog is not selected.");
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME = ?")) {
                ps.setString(1, database);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return Namespace.invalid(
                                "MySQL target database does not exist or current user lacks privilege to inspect it: "
                                        + database);
                    }
                }
            }
            return Namespace.valid(database, null);
        }

        // H2 / generic JDBC fallback
        String catalog = target.catalog() != null ? target.catalog() : connection.getCatalog();
        String schema = target.schema() != null ? target.schema() : connection.getSchema();
        if (target.schema() != null) {
            boolean found = false;
            try (ResultSet schemas = meta.getSchemas(catalog, null)) {
                while (schemas.next()) {
                    String name = schemas.getString("TABLE_SCHEM");
                    if (name != null && name.equalsIgnoreCase(target.schema())) {
                        schema = name;
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                return Namespace.invalid("Target schema does not exist: " + target.schema());
            }
        }
        return Namespace.valid(catalog, schema);
    }

    private CatalogSnapshot loadCatalogSnapshot(Connection connection,
                                                DatabaseMetaData meta,
                                                String dialectId,
                                                Namespace namespace,
                                                SchemaTarget target,
                                                SchemaDefinition definition) throws SQLException {
        var expectedLogicalTables = new HashSet<String>();
        for (SchemaRequirement req : definition.requirements()) {
            expectedLogicalTables.add(req.objectSpec().logicalTable());
        }
        var physicalNames = new ArrayList<String>(expectedLogicalTables.size());
        for (String logical : expectedLogicalTables) {
            physicalNames.add(target.resolveTable(logical));
        }

        return switch (dialectId) {
            case "postgresql" -> loadPostgreSqlSnapshot(connection, namespace.schema(), physicalNames);
            case "mysql" -> loadMySqlSnapshot(connection, namespace.catalog(), physicalNames);
            default -> loadGenericJdbcSnapshot(meta, namespace.catalog(), namespace.schema(), physicalNames);
        };
    }

    private CatalogSnapshot loadPostgreSqlSnapshot(Connection connection,
                                                   String schema,
                                                   List<String> physicalTables) throws SQLException {
        var tables = new LinkedHashMap<String, TableSnapshot>();
        for (String expectedName : physicalTables) {
            String actualTableName = null;
            long tableOid = -1L;
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT c.oid, c.relname
                      FROM pg_catalog.pg_class c
                      JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
                     WHERE n.nspname = ?
                       AND lower(c.relname) = lower(?)
                       AND c.relkind IN ('r', 'p')
                    """)) {
                ps.setString(1, schema);
                ps.setString(2, expectedName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        tableOid = rs.getLong(1);
                        actualTableName = rs.getString(2);
                    }
                }
            }
            if (actualTableName == null) {
                continue;
            }

            // Columns
            var columns = new LinkedHashMap<String, ColumnSnapshot>();
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT a.attname, NOT a.attnotnull AS is_nullable
                      FROM pg_catalog.pg_attribute a
                     WHERE a.attrelid = ?
                       AND a.attnum > 0
                       AND NOT a.attisdropped
                     ORDER BY a.attnum
                    """)) {
                ps.setLong(1, tableOid);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String colName = rs.getString(1);
                        boolean nullable = rs.getBoolean(2);
                        columns.put(normalize(colName), new ColumnSnapshot(colName, nullable));
                    }
                }
            }

            // Indexes & primary key from pg_index
            var indexes = new ArrayList<IndexSnapshot>();
            var pkCols = new ArrayList<String>();
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT ic.relname AS index_name,
                           i.indisunique,
                           i.indisprimary,
                           i.indisvalid,
                           i.indisready,
                           am.amname AS index_type,
                           pg_catalog.pg_get_expr(i.indpred, i.indrelid) AS filter_expr,
                           i.indnkeyatts,
                           i.indkey::int2[] AS indkey_arr
                      FROM pg_catalog.pg_index i
                      JOIN pg_catalog.pg_class ic ON ic.oid = i.indexrelid
                      JOIN pg_catalog.pg_am am ON am.oid = ic.relam
                     WHERE i.indrelid = ?
                     ORDER BY ic.relname
                    """)) {
                ps.setLong(1, tableOid);
                var attNumToName = loadPgAttributeMap(connection, tableOid);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String idxName = rs.getString("index_name");
                        boolean unique = rs.getBoolean("indisunique");
                        boolean primary = rs.getBoolean("indisprimary");
                        boolean valid = rs.getBoolean("indisvalid") && rs.getBoolean("indisready");
                        String rawType = rs.getString("index_type");
                        String indexType = normalizeIndexType(rawType);
                        String filterExpr = rs.getString("filter_expr");
                        int keyCount = rs.getInt("indnkeyatts");
                        java.sql.Array sqlArray = rs.getArray("indkey_arr");
                        Object[] rawNums = sqlArray != null ? (Object[]) sqlArray.getArray() : new Object[0];

                        var colList = new ArrayList<String>(keyCount);
                        boolean expressionBased = false;
                        int bound = Math.min(keyCount, rawNums.length);
                        for (int k = 0; k < bound; k++) {
                            int attNum = ((Number) rawNums[k]).intValue();
                            if (attNum == 0) {
                                expressionBased = true;
                            } else {
                                String colName = attNumToName.get(attNum);
                                if (colName != null) {
                                    colList.add(normalize(colName));
                                }
                            }
                        }
                        if (primary && valid) {
                            pkCols.clear();
                            pkCols.addAll(colList);
                        }
                        indexes.add(new IndexSnapshot(
                                idxName, colList, unique, primary, valid, indexType, filterExpr,
                                expressionBased, false));
                    }
                }
            }

            tables.put(normalize(actualTableName), new TableSnapshot(actualTableName, columns, pkCols, indexes));
        }
        return new CatalogSnapshot(tables);
    }

    private Map<Integer, String> loadPgAttributeMap(Connection connection, long tableOid) throws SQLException {
        var map = new LinkedHashMap<Integer, String>();
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT attnum, attname
                  FROM pg_catalog.pg_attribute
                 WHERE attrelid = ?
                   AND attnum > 0
                   AND NOT attisdropped
                """)) {
            ps.setLong(1, tableOid);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getInt(1), rs.getString(2));
                }
            }
        }
        return map;
    }

    private CatalogSnapshot loadMySqlSnapshot(Connection connection,
                                              String database,
                                              List<String> physicalTables) throws SQLException {
        var tables = new LinkedHashMap<String, TableSnapshot>();
        for (String expectedName : physicalTables) {
            String actualTableName = null;
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT TABLE_NAME
                      FROM information_schema.TABLES
                     WHERE TABLE_SCHEMA = ?
                       AND LOWER(TABLE_NAME) = LOWER(?)
                       AND TABLE_TYPE = 'BASE TABLE'
                    """)) {
                ps.setString(1, database);
                ps.setString(2, expectedName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        actualTableName = rs.getString(1);
                    }
                }
            }
            if (actualTableName == null) {
                continue;
            }

            var columns = new LinkedHashMap<String, ColumnSnapshot>();
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT COLUMN_NAME, IS_NULLABLE
                      FROM information_schema.COLUMNS
                     WHERE TABLE_SCHEMA = ?
                       AND TABLE_NAME = ?
                     ORDER BY ORDINAL_POSITION
                    """)) {
                ps.setString(1, database);
                ps.setString(2, actualTableName);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String colName = rs.getString(1);
                        boolean nullable = "YES".equalsIgnoreCase(rs.getString(2));
                        columns.put(normalize(colName), new ColumnSnapshot(colName, nullable));
                    }
                }
            }

            record StatRow(String indexName, boolean unique, String indexType, @Nullable String columnName,
                           @Nullable String expression, @Nullable Long subPart, boolean visible) {}
            var byIndex = new LinkedHashMap<String, List<StatRow>>();
            try (PreparedStatement ps = connection.prepareStatement("""
                    SELECT INDEX_NAME, NON_UNIQUE, INDEX_TYPE, COLUMN_NAME, EXPRESSION, SUB_PART, IS_VISIBLE
                      FROM information_schema.STATISTICS
                     WHERE TABLE_SCHEMA = ?
                       AND TABLE_NAME = ?
                     ORDER BY INDEX_NAME, SEQ_IN_INDEX
                    """)) {
                ps.setString(1, database);
                ps.setString(2, actualTableName);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String idxName = rs.getString("INDEX_NAME");
                        boolean unique = rs.getInt("NON_UNIQUE") == 0;
                        String idxType = normalizeIndexType(rs.getString("INDEX_TYPE"));
                        String colName = rs.getString("COLUMN_NAME");
                        String expr = rs.getString("EXPRESSION");
                        Long subPart = rs.getObject("SUB_PART") != null ? rs.getLong("SUB_PART") : null;
                        boolean visible = !"NO".equalsIgnoreCase(rs.getString("IS_VISIBLE"));
                        byIndex.computeIfAbsent(idxName, k -> new ArrayList<>())
                                .add(new StatRow(idxName, unique, idxType, colName, expr, subPart, visible));
                    }
                }
            }

            var pkCols = new ArrayList<String>();
            var indexes = new ArrayList<IndexSnapshot>();
            for (var entry : byIndex.entrySet()) {
                String idxName = entry.getKey();
                List<StatRow> rows = entry.getValue();
                boolean unique = rows.getFirst().unique();
                boolean primary = "PRIMARY".equalsIgnoreCase(idxName);
                boolean visible = rows.stream().allMatch(StatRow::visible);
                String idxType = rows.getFirst().indexType();
                boolean expressionBased = false;
                boolean hasSubPart = false;
                var cols = new ArrayList<String>(rows.size());
                for (StatRow row : rows) {
                    if (row.expression() != null && !row.expression().isBlank()) {
                        expressionBased = true;
                    } else if (row.columnName() != null) {
                        cols.add(normalize(row.columnName()));
                    }
                    if (row.subPart() != null) {
                        hasSubPart = true;
                    }
                }
                if (primary) {
                    pkCols.addAll(cols);
                }
                indexes.add(new IndexSnapshot(
                        idxName, cols, unique, primary, visible, idxType, null, expressionBased, hasSubPart));
            }

            tables.put(normalize(actualTableName), new TableSnapshot(actualTableName, columns, pkCols, indexes));
        }
        return new CatalogSnapshot(tables);
    }

    private CatalogSnapshot loadGenericJdbcSnapshot(DatabaseMetaData meta,
                                                    @Nullable String catalog,
                                                    @Nullable String schema,
                                                    List<String> physicalTables) throws SQLException {
        var tables = new LinkedHashMap<String, TableSnapshot>();
        var actualTableMap = new LinkedHashMap<String, String>();
        try (ResultSet rs = meta.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (name != null) {
                    actualTableMap.put(normalize(name), name);
                }
            }
        }

        for (String expected : physicalTables) {
            String actualTableName = actualTableMap.get(normalize(expected));
            if (actualTableName == null) {
                continue;
            }
            var columns = new LinkedHashMap<String, ColumnSnapshot>();
            try (ResultSet rs = meta.getColumns(catalog, schema, actualTableName, "%")) {
                while (rs.next()) {
                    String colName = rs.getString("COLUMN_NAME");
                    int nullable = rs.getInt("NULLABLE");
                    columns.put(normalize(colName),
                            new ColumnSnapshot(colName, nullable != DatabaseMetaData.columnNoNulls));
                }
            }

            var pkBySeq = new LinkedHashMap<Short, String>();
            try (ResultSet rs = meta.getPrimaryKeys(catalog, schema, actualTableName)) {
                while (rs.next()) {
                    pkBySeq.put(rs.getShort("KEY_SEQ"), normalize(rs.getString("COLUMN_NAME")));
                }
            }
            List<String> pkCols = pkBySeq.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(Map.Entry::getValue)
                    .toList();

            record RawIdx(short ordinal, String col, boolean unique, String type, @Nullable String filter) {}
            var rawByIdx = new LinkedHashMap<String, List<RawIdx>>();
            try (ResultSet rs = meta.getIndexInfo(catalog, schema, actualTableName, false, false)) {
                while (rs.next()) {
                    short type = rs.getShort("TYPE");
                    if (type == DatabaseMetaData.tableIndexStatistic) {
                        continue;
                    }
                    String idxName = rs.getString("INDEX_NAME");
                    String colName = rs.getString("COLUMN_NAME");
                    if (idxName == null || colName == null) {
                        continue;
                    }
                    short ordinal = rs.getShort("ORDINAL_POSITION");
                    boolean unique = !rs.getBoolean("NON_UNIQUE");
                    String filter = rs.getString("FILTER_CONDITION");
                    String idxType = type == DatabaseMetaData.tableIndexHashed ? "HASH" : "BTREE";
                    rawByIdx.computeIfAbsent(idxName, k -> new ArrayList<>())
                            .add(new RawIdx(ordinal, normalize(colName), unique, idxType, filter));
                }
            }

            var indexes = new ArrayList<IndexSnapshot>();
            for (var entry : rawByIdx.entrySet()) {
                List<RawIdx> sorted = entry.getValue().stream()
                        .sorted((a, b) -> Short.compare(a.ordinal(), b.ordinal()))
                        .toList();
                List<String> cols = sorted.stream().map(RawIdx::col).toList();
                boolean unique = sorted.getFirst().unique();
                boolean primary = unique && cols.equals(pkCols) && !pkCols.isEmpty();
                indexes.add(new IndexSnapshot(
                        entry.getKey(), cols, unique, primary, true,
                        sorted.getFirst().type(), sorted.getFirst().filter(), false, false));
            }

            tables.put(normalize(actualTableName), new TableSnapshot(actualTableName, columns, pkCols, indexes));
        }
        return new CatalogSnapshot(tables);
    }

    private static SchemaReport incompleteReport(SchemaTarget target,
                                                 SchemaDefinition definition,
                                                 @Nullable String dialectId,
                                                 @Nullable String databaseVersion,
                                                 int majorVersion,
                                                 String error) {
        var findings = definition.requirements().stream()
                .map(req -> RequirementFinding.unknown(
                        req,
                        "Unable to verify requirement: " + error,
                        "Verify database connectivity, target schema existence, and read-only metadata privileges."))
                .toList();
        return new SchemaReport(
                target,
                definition.capability(),
                dialectId,
                databaseVersion,
                majorVersion,
                InspectionStatus.INCOMPLETE,
                findings,
                List.of(error),
                false);
    }

    private static String normalize(String identifier) {
        return identifier.trim().toLowerCase(Locale.ROOT);
    }

    private static List<String> normalizeAll(List<String> identifiers) {
        return identifiers.stream().map(JdbcSchemaInspector::normalize).toList();
    }

    private static String normalizeIndexType(@Nullable String rawType) {
        if (rawType == null || rawType.isBlank()) {
            return "BTREE";
        }
        String upper = rawType.trim().toUpperCase(Locale.ROOT);
        if (upper.equals("BTREE") || upper.equals("B-TREE")) {
            return "BTREE";
        }
        return upper;
    }

    private static String sanitizeSqlError(SQLException failure) {
        return sanitizeMessage(failure);
    }

    /// Strips any potential JDBC URLs or credentials from diagnostic messages.
    static String sanitizeMessage(Throwable failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        return message
                .replaceAll("jdbc:[^\\s,;]+", "jdbc:<redacted>")
                .replaceAll("(?i)(password|passwd|pwd|secret|token)\\s*=\\s*[^\\s,;]+", "$1=<redacted>");
    }

    private record Namespace(boolean valid, @Nullable String catalog, @Nullable String schema, @Nullable String error) {
        static Namespace valid(@Nullable String catalog, @Nullable String schema) {
            return new Namespace(true, catalog, schema, null);
        }

        static Namespace invalid(String error) {
            return new Namespace(false, null, null, error);
        }
    }

    private record CatalogSnapshot(Map<String, TableSnapshot> tables) {}

    private record TableSnapshot(
            String physicalName,
            Map<String, ColumnSnapshot> columns,
            List<String> primaryKeyColumns,
            List<IndexSnapshot> indexes
    ) {}

    private record ColumnSnapshot(String physicalName, boolean nullable) {}

    private record IndexSnapshot(
            String physicalName,
            List<String> columns,
            boolean unique,
            boolean primary,
            boolean valid,
            String indexType,
            @Nullable String filterExpression,
            boolean expressionBased,
            boolean hasPrefixSubPart
    ) {}
}
