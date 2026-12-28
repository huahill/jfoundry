package io.huahill.jfoundry.infrastructure.inbox.jdbc;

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

/// Schema contract owned by {@link JdbcInboxMessageStore}.
///
/// The unique constraint on {@code (consumer_name, message_id)} is {@link RequirementNecessity#REQUIRED}
/// for deduplication correctness. If missing on an existing table, adding it is {@link MigrationAuthorization#MANUAL_ONLY}
/// so a DBA deduplicates existing rows first; startup is blocked under all migration modes.
public final class InboxSchemaContract {

    public static final String STEP_V001_CREATE_TABLE = "inbox:V001:create_table";
    public static final String STEP_V001_UNIQUE_CONSUMER_MESSAGE = "inbox:V001:unique_consumer_message";
    public static final String REQ_UNIQUE_CONSUMER_MESSAGE = "inbox.unique.consumer_message";

    private static final DialectScript COMMON_CREATE = new DialectScript(
            "common",
            "jfoundry/sql/inbox/common/create_inbox_message.sql",
            "af868e0d3b6e40222b400157b7993ca8d8fc01baf5554067064e24ef6214141b",
            0, false, true);

    private static final SchemaDefinition DEFINITION = build();

    private InboxSchemaContract() {
    }

    public static SchemaDefinition definition() {
        return DEFINITION;
    }

    private static SchemaDefinition build() {
        var requirements = new ArrayList<SchemaRequirement>();
        var tableReqs = new ArrayList<String>();

        String tableId = "inbox.table.inbox_message";
        requirements.add(new SchemaRequirement(
                tableId, SchemaCapabilities.INBOX, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.TableSpec(JdbcInboxMessageStore.LOGICAL_TABLE),
                "Inbox message table",
                "Consumer idempotency fails without the inbox table.",
                STEP_V001_CREATE_TABLE));
        tableReqs.add(tableId);

        String pkId = "inbox.pk.id";
        requirements.add(new SchemaRequirement(
                pkId, SchemaCapabilities.INBOX, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.PrimaryKeySpec(JdbcInboxMessageStore.LOGICAL_TABLE, List.of("id")),
                "Primary key (id) on inbox_message",
                "Inbox row ownership checks require primary key (id).",
                STEP_V001_CREATE_TABLE));
        tableReqs.add(pkId);

        addColumn(requirements, tableReqs, "message_id", true);
        addColumn(requirements, tableReqs, "consumer_name", true);
        addColumn(requirements, tableReqs, "status", true);
        addColumn(requirements, tableReqs, "processed_at", false);
        addColumn(requirements, tableReqs, "claimed_at", false);
        addColumn(requirements, tableReqs, "claim_token", false);
        addColumn(requirements, tableReqs, "created_at", true);
        addColumn(requirements, tableReqs, "updated_at", true);

        requirements.add(new SchemaRequirement(
                REQ_UNIQUE_CONSUMER_MESSAGE,
                SchemaCapabilities.INBOX,
                "V001",
                RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.UniqueConstraintSpec(
                        JdbcInboxMessageStore.LOGICAL_TABLE,
                        List.of("consumer_name", "message_id"),
                        "uk_inbox_consumer_message"),
                "Unique constraint on inbox_message (consumer_name, message_id)",
                "Without unique (consumer_name, message_id), duplicate deliveries are processed more than once.",
                STEP_V001_UNIQUE_CONSUMER_MESSAGE));

        requirements.add(new SchemaRequirement(
                "inbox.index.processed_at",
                SchemaCapabilities.INBOX,
                "V001",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree(
                        JdbcInboxMessageStore.LOGICAL_TABLE, "idx_inbox_processed_at", List.of("processed_at")),
                "Inbox processed_at index",
                "Cleanup queries scan inbox_message without idx_inbox_processed_at.",
                STEP_V001_CREATE_TABLE));

        requirements.add(new SchemaRequirement(
                "inbox.index.claim",
                SchemaCapabilities.INBOX,
                "V001",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree(
                        JdbcInboxMessageStore.LOGICAL_TABLE, "idx_inbox_claim", List.of("status", "claimed_at")),
                "Inbox claim recovery index (status, claimed_at)",
                "Expired lease scans read full inbox_message without idx_inbox_claim.",
                STEP_V001_CREATE_TABLE));

        var createStep = new MigrationStep(
                STEP_V001_CREATE_TABLE,
                SchemaCapabilities.INBOX,
                "V001",
                "2.0.0",
                RequirementNecessity.REQUIRED,
                MigrationAuthorization.SAFE,
                List.of(),
                tableReqs,
                Map.of("common", COMMON_CREATE),
                "Install the inbox table from jfoundry/sql/inbox/common/create_inbox_message.sql.");

        var uniqueStep = new MigrationStep(
                STEP_V001_UNIQUE_CONSUMER_MESSAGE,
                SchemaCapabilities.INBOX,
                "V001",
                "2.0.0",
                RequirementNecessity.REQUIRED,
                MigrationAuthorization.MANUAL_ONLY,
                List.of(STEP_V001_CREATE_TABLE),
                List.of(REQ_UNIQUE_CONSUMER_MESSAGE),
                Map.of(),
                "Deduplicate existing rows and manually add UNIQUE (consumer_name, message_id) on <prefix>inbox_message.");

        return new SchemaDefinition(
                SchemaCapabilities.INBOX,
                "V001",
                requirements,
                List.of(createStep, uniqueStep),
                Map.of("common", COMMON_CREATE));
    }

    private static void addColumn(List<SchemaRequirement> requirements, List<String> tableReqs,
                                  String column, boolean notNull) {
        String id = "inbox.col." + column;
        requirements.add(new SchemaRequirement(
                id, SchemaCapabilities.INBOX, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.ColumnSpec(JdbcInboxMessageStore.LOGICAL_TABLE, column, notNull),
                "Inbox column " + column,
                "Inbox claim and settlement fail without column " + column,
                STEP_V001_CREATE_TABLE));
        tableReqs.add(id);
    }
}
