package io.huahill.jfoundry.infrastructure.schema;

import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;

/// Logical and physical scope of a schema inspection or migration target.
public record SchemaTarget(
        String targetId,
        @Nullable String catalog,
        @Nullable String schema,
        String tablePrefix,
        @Nullable String tenantId,
        boolean explicit
) {

    public SchemaTarget {
        if (targetId == null || targetId.isBlank()) {
            throw new IllegalArgumentException("targetId must not be blank");
        }
        tablePrefix = TablePrefix.validate(tablePrefix);
        if (catalog != null && catalog.isBlank()) {
            catalog = null;
        }
        if (schema != null && schema.isBlank()) {
            schema = null;
        }
        if (tenantId != null && tenantId.isBlank()) {
            tenantId = null;
        }
        if (tenantId != null && !explicit) {
            throw new IllegalArgumentException("Multi-tenant schema targets must be explicitly scoped");
        }
    }

    /// Creates the default target using the default {@code jfoundry_} prefix.
    public static SchemaTarget defaultTarget() {
        return new SchemaTarget("default", null, null, TablePrefix.DEFAULT, null, true);
    }

    /// Creates a target with a specific table prefix in the connection's default catalog/schema.
    public static SchemaTarget withPrefix(String targetId, String tablePrefix) {
        return new SchemaTarget(targetId, null, null, tablePrefix, null, true);
    }

    /// Creates an explicit multi-tenant target scoped by schema and table prefix.
    public static SchemaTarget forTenant(String tenantId, @Nullable String catalog, @Nullable String schema,
                                         String tablePrefix) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenantId must not be blank");
        }
        return new SchemaTarget("tenant:" + tenantId, catalog, schema, tablePrefix, tenantId, true);
    }

    /// Resolves a physical table name for this target.
    public String resolveTable(String logicalName) {
        return TablePrefix.table(tablePrefix, logicalName);
    }

    /// Computes a canonical physical lock scope independent of datasource alias, application instance,
    /// or framework version.
    public String canonicalLockScope(@Nullable String resolvedCatalog, @Nullable String resolvedSchema) {
        String effectiveCatalog = normalizeScopePart(catalog != null ? catalog : resolvedCatalog);
        String effectiveSchema = normalizeScopePart(schema != null ? schema : resolvedSchema);
        String normalizedPrefix = tablePrefix.toLowerCase(Locale.ROOT);
        return "jfoundry:schema:" + effectiveCatalog + ":" + effectiveSchema + ":" + normalizedPrefix;
    }

    private static String normalizeScopePart(@Nullable String value) {
        return value == null || value.isBlank() ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
