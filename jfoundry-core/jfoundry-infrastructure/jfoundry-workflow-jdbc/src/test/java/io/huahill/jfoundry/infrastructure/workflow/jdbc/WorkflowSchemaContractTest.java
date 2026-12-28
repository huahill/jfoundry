package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.infrastructure.schema.DialectScript;
import io.huahill.jfoundry.infrastructure.schema.JdbcSchemaInspector;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.MigrationPlan;
import io.huahill.jfoundry.infrastructure.schema.MigrationStep;
import io.huahill.jfoundry.infrastructure.schema.RequirementStatus;
import io.huahill.jfoundry.infrastructure.schema.SchemaPlanner;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaReport;
import io.huahill.jfoundry.infrastructure.schema.SchemaReportRenderer;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowSchemaContractTest {

    @Test
    void verifiesAllDeclaredChecksumsMatchPackagedSqlResources() {
        var def = WorkflowSchemaContract.definition();
        ClassLoader cl = getClass().getClassLoader();
        for (DialectScript script : def.fullCreateScripts().values()) {
            assertThat(SqlScriptResources.loadAndVerify(script, cl)).isNotBlank();
        }
        for (MigrationStep step : def.steps()) {
            for (DialectScript script : step.dialectScripts().values()) {
                assertThat(SqlScriptResources.loadAndVerify(script, cl)).isNotBlank();
            }
        }
    }

    @Test
    void inspectsFullAndLegacy200WorkflowSchemaOnH2AndExportsDbaSql() throws Exception {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        var def = WorkflowSchemaContract.definition();
        var inspector = new JdbcSchemaInspector();

        try (var conn = DriverManager.getConnection(url); var stmt = conn.createStatement()) {
            // Install 2.0.0 workflow schema without the three V002 task indexes.
            String rawPg = SqlScriptResources.loadAndVerify(def.fullCreateScriptFor("postgresql").orElseThrow(),
                    getClass().getClassLoader());
            for (String sql : SqlScriptResources.splitStatements(rawPg)) {
                if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                    stmt.execute(sql);
                }
            }

            SchemaReport report = inspector.inspect(conn, SchemaTarget.defaultTarget(), def);
            assertThat(report.finding(WorkflowSchemaContract.REQ_IDX_TASK_STAGE_STATUS).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(report.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_LEASE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(report.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_TIMEOUT).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);

            assertThat(SchemaPlanner.verify(report, SchemaPolicy.defaults()).verdict())
                    .isEqualTo(SchemaVerificationResult.Verdict.WARN);
            assertThat(SchemaPlanner.verify(report, SchemaPolicy.of(MigrationMode.MANUAL, true)).verdict())
                    .isEqualTo(SchemaVerificationResult.Verdict.FAIL);

            // Simulate PostgreSQL report to test DBA SQL export rendering with custom prefix.
            var pgSimulated = new SchemaReport(
                    SchemaTarget.withPrefix("orders", "orders_"),
                    def.capability(), "postgresql", "16.4", 16,
                    report.inspectionStatus(), report.findings(), report.errors(), false);
            MigrationPlan plan = SchemaPlanner.plan(def, pgSimulated, SchemaPolicy.defaults());
            String dbaSql = SchemaReportRenderer.renderDbaPlanSql(def, pgSimulated, plan, getClass().getClassLoader());
            assertThat(dbaSql)
                    .contains("CREATE INDEX CONCURRENTLY orders_workflow_task_stage_status")
                    .contains("ON orders_workflow_task (stage_id, task_status)")
                    .contains("Execute outside a transaction block.");
        }
    }
}
