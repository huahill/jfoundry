package io.huahill.jfoundry.infrastructure.schema;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/// Declarative specification of a database object required or recommended by a framework capability.
public sealed interface SchemaObjectSpec
        permits SchemaObjectSpec.TableSpec,
                SchemaObjectSpec.ColumnSpec,
                SchemaObjectSpec.PrimaryKeySpec,
                SchemaObjectSpec.UniqueConstraintSpec,
                SchemaObjectSpec.IndexSpec {

    /// Logical table suffix (without prefix), e.g. {@code workflow_task} or {@code outbox_message}.
    String logicalTable();

    /// Requires a physical table {@code <prefix><logicalTable>} to exist.
    record TableSpec(String logicalTable) implements SchemaObjectSpec {
        public TableSpec {
            requireNonBlank(logicalTable, "logicalTable");
        }
    }

    /// Requires a physical column on {@code <prefix><logicalTable>}.
    record ColumnSpec(String logicalTable, String columnName, boolean mustBeNotNull) implements SchemaObjectSpec {
        public ColumnSpec {
            requireNonBlank(logicalTable, "logicalTable");
            requireNonBlank(columnName, "columnName");
        }
    }

    /// Requires a primary key with the exact ordered columns on {@code <prefix><logicalTable>}.
    record PrimaryKeySpec(String logicalTable, List<String> columns) implements SchemaObjectSpec {
        public PrimaryKeySpec {
            requireNonBlank(logicalTable, "logicalTable");
            columns = copyColumns(columns);
        }
    }

    /// Requires a unique constraint or unique index covering the exact column set (unfiltered, valid).
    record UniqueConstraintSpec(
            String logicalTable,
            List<String> columns,
            @Nullable String preferredName
    ) implements SchemaObjectSpec {
        public UniqueConstraintSpec {
            requireNonBlank(logicalTable, "logicalTable");
            columns = copyColumns(columns);
            if (preferredName != null && preferredName.isBlank()) {
                preferredName = null;
            }
        }
    }

    /// Requires an index with exact column order, uniqueness, index type, filter predicate, and validity.
    record IndexSpec(
            String logicalTable,
            String preferredName,
            List<String> columns,
            boolean unique,
            String indexType,
            @Nullable String filterExpression,
            boolean expressionBased
    ) implements SchemaObjectSpec {
        public IndexSpec {
            requireNonBlank(logicalTable, "logicalTable");
            requireNonBlank(preferredName, "preferredName");
            columns = copyColumns(columns);
            indexType = (indexType == null || indexType.isBlank())
                    ? "BTREE"
                    : indexType.trim().toUpperCase(Locale.ROOT);
            if (filterExpression != null && filterExpression.isBlank()) {
                filterExpression = null;
            }
        }

        /// Creates a standard non-unique, unfiltered B-tree index specification.
        public static IndexSpec btree(String logicalTable, String preferredName, List<String> columns) {
            return new IndexSpec(logicalTable, preferredName, columns, false, "BTREE", null, false);
        }
    }

    private static void requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }

    private static List<String> copyColumns(List<String> columns) {
        Objects.requireNonNull(columns, "columns must not be null");
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("columns must not be empty");
        }
        for (String col : columns) {
            if (col == null || col.isBlank()) {
                throw new IllegalArgumentException("column name must not be blank");
            }
        }
        return List.copyOf(columns);
    }
}
