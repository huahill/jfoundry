package io.huahill.jfoundry.infrastructure.workflow.jdbc;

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

/// Schema contract owned by {@link JdbcWorkflowStore}.
///
/// V001 captures the five workflow tables, columns, primary keys, unique constraints, and scan index
/// shipped in JFoundry 2.0.0. V002 adds the three recommended task polling/recovery indexes as
/// individually authorized, online-DDL migration steps.
public final class WorkflowSchemaContract {

    public static final String STEP_V001_CREATE_TABLES = "workflow:V001:create_tables";
    public static final String STEP_V002_TASK_STAGE_STATUS = "workflow:V002:idx_task_stage_status";
    public static final String STEP_V002_TASK_STATUS_LEASE = "workflow:V002:idx_task_status_lease";
    public static final String STEP_V002_TASK_STATUS_TIMEOUT = "workflow:V002:idx_task_status_timeout";

    public static final String REQ_IDX_TASK_STAGE_STATUS = "workflow.index.task_stage_status";
    public static final String REQ_IDX_TASK_STATUS_LEASE = "workflow.index.task_status_lease";
    public static final String REQ_IDX_TASK_STATUS_TIMEOUT = "workflow.index.task_status_timeout";

    private static final DialectScript MYSQL_CREATE = new DialectScript(
            "mysql",
            "jfoundry/sql/workflow/mysql/create_workflow.sql",
            "498db5b66b285f6bec21b72d41916747541836d85621a162654444c30782e69a",
            8, false, true);

    private static final DialectScript PG_CREATE = new DialectScript(
            "postgresql",
            "jfoundry/sql/workflow/postgresql/create_workflow.sql",
            "f9f0db1dec84c1a101f639c4310dc1c1fa33630fd7c9f092e96328d19e2d7313",
            14, false, true);

    private static final DialectScript MYSQL_V002_1 = new DialectScript(
            "mysql",
            "jfoundry/sql/workflow/mysql/migrations/V002_1__add_workflow_task_stage_status_index.sql",
            "6a756b6716a159622495f7264fb40760df6f942e4a4270c046ddd119eb234b37",
            8, true, false);

    private static final DialectScript MYSQL_V002_2 = new DialectScript(
            "mysql",
            "jfoundry/sql/workflow/mysql/migrations/V002_2__add_workflow_task_status_lease_index.sql",
            "0b860cc4df549b90805b4fb915a5b9e21776266ac9153e8d4feed53f914b6716",
            8, true, false);

    private static final DialectScript MYSQL_V002_3 = new DialectScript(
            "mysql",
            "jfoundry/sql/workflow/mysql/migrations/V002_3__add_workflow_task_status_timeout_index.sql",
            "ca34f1bc90bd222400729af002b91511ecdfb0fa7093aaa96289f16ecc01230b",
            8, true, false);

    private static final DialectScript PG_V002_1 = new DialectScript(
            "postgresql",
            "jfoundry/sql/workflow/postgresql/migrations/V002_1__add_workflow_task_stage_status_index.sql",
            "418026e9ae9553b8feb701bf53c22113b057eae7f827d2330e1f24fe385c013e",
            14, true, false);

    private static final DialectScript PG_V002_2 = new DialectScript(
            "postgresql",
            "jfoundry/sql/workflow/postgresql/migrations/V002_2__add_workflow_task_status_lease_index.sql",
            "1ff7f02d6dd86bfd7101935fc3571924d278b94689db72cbb9dfe2a72b69e5a0",
            14, true, false);

    private static final DialectScript PG_V002_3 = new DialectScript(
            "postgresql",
            "jfoundry/sql/workflow/postgresql/migrations/V002_3__add_workflow_task_status_timeout_index.sql",
            "6cd87d42b4ff990a2ea7cee19d3e1e028b277b4db4da5a5608f076564a0501d4",
            14, true, false);

    private static final SchemaDefinition DEFINITION = build();

    private WorkflowSchemaContract() {
    }

    public static SchemaDefinition definition() {
        return DEFINITION;
    }

    private static SchemaDefinition build() {
        var requirements = new ArrayList<SchemaRequirement>();
        var v001ReqIds = new ArrayList<String>();

        for (String table : List.of(
                "workflow", "workflow_stage", "workflow_task", "workflow_task_attempt", "workflow_event")) {
            String reqId = "workflow.table." + table;
            requirements.add(new SchemaRequirement(
                    reqId, SchemaCapabilities.WORKFLOW, "V001", RequirementNecessity.REQUIRED,
                    new SchemaObjectSpec.TableSpec(table),
                    "Workflow table " + table,
                    "Workflow persistence and execution fail without table " + table,
                    STEP_V001_CREATE_TABLES));
            v001ReqIds.add(reqId);

            String pkId = "workflow.pk." + table;
            requirements.add(new SchemaRequirement(
                    pkId, SchemaCapabilities.WORKFLOW, "V001", RequirementNecessity.REQUIRED,
                    new SchemaObjectSpec.PrimaryKeySpec(table, List.of("id")),
                    "Primary key (id) on " + table,
                    "Row identity and optimistic locking require primary key on " + table,
                    STEP_V001_CREATE_TABLES));
            v001ReqIds.add(pkId);
        }

        addColumn(requirements, v001ReqIds, "workflow", "workflow_status", true);
        addColumn(requirements, v001ReqIds, "workflow", "row_version", true);
        addColumn(requirements, v001ReqIds, "workflow", "round_no", true);
        addColumn(requirements, v001ReqIds, "workflow_stage", "workflow_id", true);
        addColumn(requirements, v001ReqIds, "workflow_stage", "stage_status", true);
        addColumn(requirements, v001ReqIds, "workflow_stage", "row_version", true);
        addColumn(requirements, v001ReqIds, "workflow_task", "stage_id", true);
        addColumn(requirements, v001ReqIds, "workflow_task", "task_status", true);
        addColumn(requirements, v001ReqIds, "workflow_task", "lease_until", false);
        addColumn(requirements, v001ReqIds, "workflow_task", "timeout_at", false);
        addColumn(requirements, v001ReqIds, "workflow_task_attempt", "task_id", true);
        addColumn(requirements, v001ReqIds, "workflow_task_attempt", "certainty", true);
        addColumn(requirements, v001ReqIds, "workflow_event", "workflow_id", true);
        addColumn(requirements, v001ReqIds, "workflow_event", "event_no", true);

        addUnique(requirements, v001ReqIds, "workflow.unique.stage_key", "workflow_stage",
                List.of("workflow_id", "stage_key"), "Duplicate workflow stages can corrupt execution state.");
        addUnique(requirements, v001ReqIds, "workflow.unique.task_key", "workflow_task",
                List.of("stage_id", "task_key"), "Duplicate workflow tasks can execute twice.");
        addUnique(requirements, v001ReqIds, "workflow.unique.attempt_no", "workflow_task_attempt",
                List.of("task_id", "attempt_no"), "Duplicate attempt numbers break audit and retry invariants.");
        addUnique(requirements, v001ReqIds, "workflow.unique.event_no", "workflow_event",
                List.of("workflow_id", "event_no"), "Duplicate event numbers break workflow event ordering.");

        requirements.add(new SchemaRequirement(
                "workflow.index.workflow_scan",
                SchemaCapabilities.WORKFLOW,
                "V001",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree("workflow", "jfoundry_workflow_scan",
                        List.of("workflow_status", "id")),
                "Workflow status scan index (workflow_status, id)",
                "Worker polling performs full scans of workflow rows without this index.",
                STEP_V001_CREATE_TABLES));

        requirements.add(new SchemaRequirement(
                REQ_IDX_TASK_STAGE_STATUS,
                SchemaCapabilities.WORKFLOW,
                "V002",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree("workflow_task", "jfoundry_workflow_task_stage_status",
                        List.of("stage_id", "task_status")),
                "Workflow task lookup index (stage_id, task_status)",
                "Stage-level task dispatch scans workflow_task without this index.",
                STEP_V002_TASK_STAGE_STATUS));

        requirements.add(new SchemaRequirement(
                REQ_IDX_TASK_STATUS_LEASE,
                SchemaCapabilities.WORKFLOW,
                "V002",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree("workflow_task", "jfoundry_workflow_task_status_lease",
                        List.of("task_status", "lease_until")),
                "Workflow task lease recovery index (task_status, lease_until)",
                "Expired lease recovery scans workflow_task without this index.",
                STEP_V002_TASK_STATUS_LEASE));

        requirements.add(new SchemaRequirement(
                REQ_IDX_TASK_STATUS_TIMEOUT,
                SchemaCapabilities.WORKFLOW,
                "V002",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree("workflow_task", "jfoundry_workflow_task_status_timeout",
                        List.of("task_status", "timeout_at")),
                "Workflow task timeout scan index (task_status, timeout_at)",
                "Timeout detection scans workflow_task without this index.",
                STEP_V002_TASK_STATUS_TIMEOUT));

        var v001Step = new MigrationStep(
                STEP_V001_CREATE_TABLES,
                SchemaCapabilities.WORKFLOW,
                "V001",
                "2.0.0",
                RequirementNecessity.REQUIRED,
                MigrationAuthorization.SAFE,
                List.of(),
                v001ReqIds,
                Map.of("mysql", MYSQL_CREATE, "postgresql", PG_CREATE),
                "Install the five workflow tables from jfoundry/sql/workflow/{mysql,postgresql}/create_workflow.sql.");

        var v002Step1 = new MigrationStep(
                STEP_V002_TASK_STAGE_STATUS,
                SchemaCapabilities.WORKFLOW,
                "V002",
                "2.1.0",
                RequirementNecessity.RECOMMENDED,
                MigrationAuthorization.EXPLICIT,
                List.of(STEP_V001_CREATE_TABLES),
                List.of(REQ_IDX_TASK_STAGE_STATUS),
                Map.of("mysql", MYSQL_V002_1, "postgresql", PG_V002_1),
                "Create online index (stage_id, task_status) on <prefix>workflow_task via V002_1 script.");

        var v002Step2 = new MigrationStep(
                STEP_V002_TASK_STATUS_LEASE,
                SchemaCapabilities.WORKFLOW,
                "V002",
                "2.1.0",
                RequirementNecessity.RECOMMENDED,
                MigrationAuthorization.EXPLICIT,
                List.of(STEP_V001_CREATE_TABLES),
                List.of(REQ_IDX_TASK_STATUS_LEASE),
                Map.of("mysql", MYSQL_V002_2, "postgresql", PG_V002_2),
                "Create online index (task_status, lease_until) on <prefix>workflow_task via V002_2 script.");

        var v002Step3 = new MigrationStep(
                STEP_V002_TASK_STATUS_TIMEOUT,
                SchemaCapabilities.WORKFLOW,
                "V002",
                "2.1.0",
                RequirementNecessity.RECOMMENDED,
                MigrationAuthorization.EXPLICIT,
                List.of(STEP_V001_CREATE_TABLES),
                List.of(REQ_IDX_TASK_STATUS_TIMEOUT),
                Map.of("mysql", MYSQL_V002_3, "postgresql", PG_V002_3),
                "Create online index (task_status, timeout_at) on <prefix>workflow_task via V002_3 script.");

        return new SchemaDefinition(
                SchemaCapabilities.WORKFLOW,
                "V002",
                requirements,
                List.of(v001Step, v002Step1, v002Step2, v002Step3),
                Map.of("mysql", MYSQL_CREATE, "postgresql", PG_CREATE));
    }

    private static void addColumn(List<SchemaRequirement> requirements, List<String> stepReqs,
                                  String table, String column, boolean notNull) {
        String id = "workflow.col." + table + "." + column;
        requirements.add(new SchemaRequirement(
                id, SchemaCapabilities.WORKFLOW, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.ColumnSpec(table, column, notNull),
                "Column " + table + "." + column,
                "Workflow JDBC queries fail without column " + table + "." + column,
                STEP_V001_CREATE_TABLES));
        stepReqs.add(id);
    }

    private static void addUnique(List<SchemaRequirement> requirements, List<String> stepReqs,
                                  String id, String table, List<String> columns, String impact) {
        requirements.add(new SchemaRequirement(
                id, SchemaCapabilities.WORKFLOW, "V001", RequirementNecessity.REQUIRED,
                new SchemaObjectSpec.UniqueConstraintSpec(table, columns, null),
                "Unique constraint on " + table + " " + columns,
                impact,
                STEP_V001_CREATE_TABLES));
        stepReqs.add(id);
    }
}
