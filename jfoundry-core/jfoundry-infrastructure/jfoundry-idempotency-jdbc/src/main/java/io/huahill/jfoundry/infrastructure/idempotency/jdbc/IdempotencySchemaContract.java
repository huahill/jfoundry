package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import io.huahill.jfoundry.infrastructure.schema.DialectScript;
import io.huahill.jfoundry.infrastructure.schema.MigrationAuthorization;
import io.huahill.jfoundry.infrastructure.schema.MigrationStep;
import io.huahill.jfoundry.infrastructure.schema.RequirementNecessity;
import io.huahill.jfoundry.infrastructure.schema.SchemaCapabilities;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;
import io.huahill.jfoundry.infrastructure.schema.SchemaObjectSpec;
import io.huahill.jfoundry.infrastructure.schema.SchemaRequirement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// Schema contract owned by {@link JdbcIdempotencyStore}.
///
/// The unique constraint on {@code (scope, idempotency_key)} is {@link RequirementNecessity#REQUIRED}
/// and {@link MigrationAuthorization#MANUAL_ONLY} if missing on an existing table, blocking startup
/// under all migration modes until resolved by a DBA.
public final class IdempotencySchemaContract {

    public static final String STEP_V001_CREATE_TABLE = "idempotency:V001:create_table";
    public static final String STEP_V001_UNIQUE_SCOPE_KEY = "idempotency:V001:unique_scope_key";
    public static final String REQ_UNIQUE_SCOPE_KEY = "idempotency.unique.scope_key";

    private static final DialectScript MYSQL_CREATE = new DialectScript(
            "mysql",
            "jfoundry/sql/idempotency/mysql/create_idempotency_record.sql",
            "9fc44c93fef8c92062d0dfe99ff1f9f23f5cb0d7a719acbed94f6dbe0cc401df",
            8, false, true);

    private static final DialectScript PG_CREATE = new DialectScript(
            "postgresql",
            "jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql",
            "78e967af9add1f2e2565fc1c7d0e1dc59364240ded749e3ae37ce40f9419847c",
            14, false, true);

    private static final SchemaDefinition DEFINITION = build();

    private IdempotencySchemaContract() {
    }

    public static SchemaDefinition definition() {
        return DEFINITION;
    }

    private static SchemaDefinition build() {
        var requirements = new ArrayList<SchemaRequirement>();
        var tableReqs = new ArrayList<String>();

        String tableId = "idempotency.table.idempotency_record";
        requirements.add(new SchemaRequirement(
                tableId, SchemaCapabilities.IDEMPOTENCY, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.TableSpec(JdbcIdempotencyStore.LOGICAL_TABLE),
                "Idempotency record table",
                "Command idempotency fails without the idempotency_record table.",
                STEP_V001_CREATE_TABLE));
        tableReqs.add(tableId);

        String pkId = "idempotency.pk.id";
        requirements.add(new SchemaRequirement(
                pkId, SchemaCapabilities.IDEMPOTENCY, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.PrimaryKeySpec(JdbcIdempotencyStore.LOGICAL_TABLE, List.of("id")),
                "Primary key (id) on idempotency_record",
                "Idempotency record updates require primary key (id).",
                STEP_V001_CREATE_TABLE));
        tableReqs.add(pkId);

        addColumn(requirements, tableReqs, "scope", true);
        addColumn(requirements, tableReqs, "idempotency_key", true);
        addColumn(requirements, tableReqs, "fingerprint", true);
        addColumn(requirements, tableReqs, "status", true);
        addColumn(requirements, tableReqs, "claim_token", false);
        addColumn(requirements, tableReqs, "result_payload", false);
        addColumn(requirements, tableReqs, "result_type", false);
        addColumn(requirements, tableReqs, "error_code", false);
        addColumn(requirements, tableReqs, "error_message", false);
        addColumn(requirements, tableReqs, "created_at", true);
        addColumn(requirements, tableReqs, "updated_at", true);
        addColumn(requirements, tableReqs, "lease_expires_at", false);
        addColumn(requirements, tableReqs, "expires_at", false);

        requirements.add(new SchemaRequirement(
                REQ_UNIQUE_SCOPE_KEY,
                SchemaCapabilities.IDEMPOTENCY,
                "V001",
                RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.UniqueConstraintSpec(
                        JdbcIdempotencyStore.LOGICAL_TABLE,
                        List.of("scope", "idempotency_key"),
                        "uk_idempotency_scope_key"),
                "Unique constraint on idempotency_record (scope, idempotency_key)",
                "Without unique (scope, idempotency_key), commands can execute more than once silently.",
                STEP_V001_UNIQUE_SCOPE_KEY));

        requirements.add(new SchemaRequirement(
                "idempotency.index.expires_at",
                SchemaCapabilities.IDEMPOTENCY,
                "V001",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree(
                        JdbcIdempotencyStore.LOGICAL_TABLE, "idx_idempotency_expires_at",
                        List.of("status", "expires_at")),
                "Idempotency expiration cleanup index (status, expires_at)",
                "Expired record purge scans the full table without idx_idempotency_expires_at.",
                STEP_V001_CREATE_TABLE));

        requirements.add(new SchemaRequirement(
                "idempotency.index.lease",
                SchemaCapabilities.IDEMPOTENCY,
                "V001",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree(
                        JdbcIdempotencyStore.LOGICAL_TABLE, "idx_idempotency_lease",
                        List.of("status", "lease_expires_at")),
                "Idempotency lease index (status, lease_expires_at)",
                "Expired lease scans read the full table without idx_idempotency_lease.",
                STEP_V001_CREATE_TABLE));

        var createStep = new MigrationStep(
                STEP_V001_CREATE_TABLE,
                SchemaCapabilities.IDEMPOTENCY,
                "V001",
                "2.1.0",
                RequirementNecessity.REQUIRED,
                MigrationAuthorization.SAFE,
                List.of(),
                tableReqs,
                Map.of("mysql", MYSQL_CREATE, "postgresql", PG_CREATE),
                "Install the idempotency table from jfoundry/sql/idempotency/{mysql,postgresql}/create_idempotency_record.sql.");

        var uniqueStep = new MigrationStep(
                STEP_V001_UNIQUE_SCOPE_KEY,
                SchemaCapabilities.IDEMPOTENCY,
                "V001",
                "2.1.0",
                RequirementNecessity.REQUIRED,
                MigrationAuthorization.MANUAL_ONLY,
                List.of(STEP_V001_CREATE_TABLE),
                List.of(REQ_UNIQUE_SCOPE_KEY),
                Map.of(),
                "Deduplicate existing rows and manually add UNIQUE (scope, idempotency_key) on <prefix>idempotency_record.");

        return new SchemaDefinition(
                SchemaCapabilities.IDEMPOTENCY,
                "V001",
                requirements,
                List.of(createStep, uniqueStep),
                Map.of("mysql", MYSQL_CREATE, "postgresql", PG_CREATE));
    }

    private static void addColumn(List<SchemaRequirement> requirements, List<String> tableReqs,
                                  String column, boolean notNull) {
        String id = "idempotency.col." + column;
        requirements.add(new SchemaRequirement(
                id, SchemaCapabilities.IDEMPOTENCY, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.ColumnSpec(JdbcIdempotencyStore.LOGICAL_TABLE, column, notNull),
                "Idempotency column " + column,
                "Idempotency claim and replay fail without column " + column,
                STEP_V001_CREATE_TABLE));
        tableReqs.add(id);
    }
}
