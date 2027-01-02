package io.huahill.jfoundry.infrastructure.outbox.jdbc;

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

/// Schema contract owned by {@link JdbcOutboxMessageStore}.
public final class OutboxSchemaContract {

    public static final String STEP_V001_CREATE_TABLE = "outbox:V001:create_table";

    private static final DialectScript MYSQL_CREATE = new DialectScript(
            "mysql",
            "jfoundry/sql/outbox/mysql/create_outbox_message.sql",
            "181d7f0f5d5ebde7eb09aef44353d81ebf1ba969f8a00f254f11d43c4e3b58bf",
            8, false, true);

    private static final DialectScript PG_CREATE = new DialectScript(
            "postgresql",
            "jfoundry/sql/outbox/postgresql/create_outbox_message.sql",
            "e4fd96eb95de689c33fd6dddb4bfcf9dc2acefe0cf7f5ea48af9d1563c2673a0",
            14, false, true);

    private static final SchemaDefinition DEFINITION = build();

    private OutboxSchemaContract() {
    }

    public static SchemaDefinition definition() {
        return DEFINITION;
    }

    private static SchemaDefinition build() {
        var requirements = new ArrayList<SchemaRequirement>();
        var v001Reqs = new ArrayList<String>();

        String tableId = "outbox.table.outbox_message";
        requirements.add(new SchemaRequirement(
                tableId, SchemaCapabilities.OUTBOX, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.TableSpec(JdbcOutboxMessageStore.LOGICAL_TABLE),
                "Outbox message table",
                "Transactional outbox recording and dispatch fail without the outbox table.",
                STEP_V001_CREATE_TABLE));
        v001Reqs.add(tableId);

        String pkId = "outbox.pk.event_id";
        requirements.add(new SchemaRequirement(
                pkId, SchemaCapabilities.OUTBOX, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.PrimaryKeySpec(JdbcOutboxMessageStore.LOGICAL_TABLE, List.of("event_id")),
                "Primary key (event_id) on outbox_message",
                "Outbox settlement and deduplication require primary key on event_id.",
                STEP_V001_CREATE_TABLE));
        v001Reqs.add(pkId);

        addColumn(requirements, v001Reqs, "topic", true);
        addColumn(requirements, v001Reqs, "payload_type", true);
        addColumn(requirements, v001Reqs, "payload_json", true);
        addColumn(requirements, v001Reqs, "traceparent", false);
        addColumn(requirements, v001Reqs, "tracestate", false);
        addColumn(requirements, v001Reqs, "status", true);
        addColumn(requirements, v001Reqs, "retry_count", true);
        addColumn(requirements, v001Reqs, "occurred_at", true);
        addColumn(requirements, v001Reqs, "next_retry_at", false);
        addColumn(requirements, v001Reqs, "claimed_at", false);
        addColumn(requirements, v001Reqs, "claimed_by", false);
        addColumn(requirements, v001Reqs, "claim_token", false);

        addIndex(requirements, "outbox.index.status_retry", "idx_outbox_status_retry",
                List.of("status", "next_retry_at"),
                "Outbox due-batch claim scans the full table without (status, next_retry_at).");
        addIndex(requirements, "outbox.index.claim", "idx_outbox_claim",
                List.of("status", "claimed_at"),
                "Outbox stuck-claim recovery scans the full table without (status, claimed_at).");
        addIndex(requirements, "outbox.index.cleanup", "idx_outbox_cleanup",
                List.of("status", "occurred_at", "event_id"),
                "Outbox terminal cleanup scans the full table without (status, occurred_at, event_id).");
        addIndex(requirements, "outbox.index.claim_token", "idx_outbox_claim_token",
                List.of("claim_token"),
                "Outbox batch claim read-back scans the full table without (claim_token).");
        addIndex(requirements, "outbox.index.aggregate", "idx_outbox_aggregate",
                List.of("aggregate_type", "aggregate_id", "aggregate_version"),
                "Aggregate event lookup scans the full table without (aggregate_type, aggregate_id, aggregate_version).");

        var createStep = new MigrationStep(
                STEP_V001_CREATE_TABLE,
                SchemaCapabilities.OUTBOX,
                "V001",
                "2.0.0",
                RequirementNecessity.REQUIRED,
                MigrationAuthorization.SAFE,
                List.of(),
                v001Reqs,
                Map.of("mysql", MYSQL_CREATE, "postgresql", PG_CREATE),
                "Install the outbox table from jfoundry/sql/outbox/{mysql,postgresql}/create_outbox_message.sql.");

        return new SchemaDefinition(
                SchemaCapabilities.OUTBOX,
                "V001",
                requirements,
                List.of(createStep),
                Map.of("mysql", MYSQL_CREATE, "postgresql", PG_CREATE));
    }

    private static void addColumn(List<SchemaRequirement> requirements, List<String> v001Reqs,
                                  String column, boolean notNull) {
        String id = "outbox.col." + column;
        requirements.add(new SchemaRequirement(
                id, SchemaCapabilities.OUTBOX, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.ColumnSpec(JdbcOutboxMessageStore.LOGICAL_TABLE, column, notNull),
                "Outbox column " + column,
                "Outbox claim, tracing, or settlement fails without column " + column,
                STEP_V001_CREATE_TABLE));
        v001Reqs.add(id);
    }

    private static void addIndex(List<SchemaRequirement> requirements, String id, String name,
                                 List<String> columns, String impact) {
        requirements.add(new SchemaRequirement(
                id, SchemaCapabilities.OUTBOX, "V001", RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree(JdbcOutboxMessageStore.LOGICAL_TABLE, name, columns),
                "Outbox index " + name + " " + columns,
                impact,
                STEP_V001_CREATE_TABLE));
    }
}
