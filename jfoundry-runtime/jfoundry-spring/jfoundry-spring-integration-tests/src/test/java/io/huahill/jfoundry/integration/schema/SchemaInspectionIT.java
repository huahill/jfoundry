package io.huahill.jfoundry.integration.schema;

import io.huahill.jfoundry.infrastructure.idempotency.jdbc.IdempotencySchemaContract;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.InboxSchemaContract;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.OutboxSchemaContract;
import io.huahill.jfoundry.infrastructure.schema.InspectionStatus;
import io.huahill.jfoundry.infrastructure.schema.JdbcSchemaInspector;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.MigrationPlan;
import io.huahill.jfoundry.infrastructure.schema.PlannedStepDisposition;
import io.huahill.jfoundry.infrastructure.schema.RequirementStatus;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;
import io.huahill.jfoundry.infrastructure.schema.SchemaPlanner;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaReport;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.WorkflowSchemaContract;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/// Real PostgreSQL 16 and MySQL 8.0 read-only schema inspection tests covering all four
/// framework storage contracts, index equivalence edge cases, read-only accounts, unknown
/// namespaces, and table prefix isolation.
@Testcontainers
class SchemaInspectionIT {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("jfoundry")
            .withUsername("postgres")
            .withPassword("postgres");

    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.0")
            .withDatabaseName("jfoundry")
            .withUsername("root")
            .withPassword("root");

    private final JdbcSchemaInspector inspector = new JdbcSchemaInspector();

    @Test
    void inspectsPostgreSqlWorkflowIndexEquivalenceConflictsReadOnlyAndPrefixes() throws Exception {
        var def = WorkflowSchemaContract.definition();
        ClassLoader cl = getClass().getClassLoader();
        String fullPgSql = SqlScriptResources.loadAndVerify(def.fullCreateScriptFor("postgresql").orElseThrow(), cl);

        try (Connection admin = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement st = admin.createStatement()) {

            // 1. Legacy 2.0.0 schema missing the three V002 task indexes.
            st.execute("CREATE SCHEMA wf_legacy");
            st.execute("SET search_path TO wf_legacy");
            for (String sql : SqlScriptResources.splitStatements(fullPgSql)) {
                if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                    st.execute(sql);
                }
            }

            SchemaTarget legacyTarget = new SchemaTarget("pg-legacy", null, "wf_legacy", "jfoundry_", null, true);
            SchemaReport legacyReport = inspector.inspect(admin, legacyTarget, def);
            assertThat(legacyReport.inspectionStatus()).isEqualTo(InspectionStatus.INSPECTED);
            assertThat(legacyReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STAGE_STATUS).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(legacyReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_LEASE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(legacyReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_TIMEOUT).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);

            // Default MANUAL warns; strict fails; AUTO_SAFE defers all 3; AUTO plans all 3.
            assertThat(SchemaPlanner.verify(legacyReport, SchemaPolicy.defaults()).verdict())
                    .isEqualTo(SchemaVerificationResult.Verdict.WARN);
            assertThat(SchemaPlanner.verify(legacyReport, SchemaPolicy.of(MigrationMode.MANUAL, true)).verdict())
                    .isEqualTo(SchemaVerificationResult.Verdict.FAIL);
            assertThat(SchemaPlanner.plan(def, legacyReport, SchemaPolicy.of(MigrationMode.AUTO_SAFE, false))
                    .executableSteps()).isEmpty();
            MigrationPlan autoPlan = SchemaPlanner.plan(def, legacyReport, SchemaPolicy.of(MigrationMode.AUTO, false));
            assertThat(autoPlan.executableSteps()).hasSize(3);

            // 2. Add: (a) differently-named equivalent index for stage_status,
            //         (b) wrong column order for status_lease,
            //         (c) partial index for status_timeout.
            st.execute("CREATE INDEX idx_alt_stage_status ON wf_legacy.jfoundry_workflow_task (stage_id, task_status)");
            st.execute("CREATE INDEX idx_wrong_order ON wf_legacy.jfoundry_workflow_task (lease_until, task_status)");
            st.execute("CREATE INDEX idx_partial_timeout ON wf_legacy.jfoundry_workflow_task (task_status, timeout_at) "
                    + "WHERE task_status = 'WAITING'");

            SchemaReport partialReport = inspector.inspect(admin, legacyTarget, def);
            var stageFinding = partialReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STAGE_STATUS).orElseThrow();
            assertThat(stageFinding.status()).isEqualTo(RequirementStatus.SATISFIED);
            assertThat(stageFinding.matchedPhysicalName()).isEqualTo("idx_alt_stage_status");
            assertThat(partialReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_LEASE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(partialReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_TIMEOUT).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(SchemaPlanner.plan(def, partialReport, SchemaPolicy.of(MigrationMode.AUTO, false))
                    .executableSteps()).hasSize(2);

            // 3. Same-name incompatible index -> CONFLICT (never overwritten).
            st.execute("CREATE INDEX jfoundry_workflow_task_status_lease "
                    + "ON wf_legacy.jfoundry_workflow_task (lease_until, task_status)");
            SchemaReport conflictReport = inspector.inspect(admin, legacyTarget, def);
            assertThat(conflictReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_LEASE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.CONFLICT);
            assertThat(SchemaPlanner.plan(def, conflictReport, SchemaPolicy.of(MigrationMode.AUTO, false))
                    .steps().stream()
                    .filter(s -> s.step().id().equals(WorkflowSchemaContract.STEP_V002_TASK_STATUS_LEASE))
                    .findFirst().orElseThrow().disposition())
                    .isEqualTo(PlannedStepDisposition.BLOCKED_CONFLICT);

            // 4. Invalid index (simulating interrupted CREATE INDEX CONCURRENTLY via pg_index.indisvalid = false).
            st.execute("CREATE INDEX jfoundry_workflow_task_status_timeout "
                    + "ON wf_legacy.jfoundry_workflow_task (task_status, timeout_at)");
            st.execute("""
                    UPDATE pg_catalog.pg_index
                       SET indisvalid = false
                     WHERE indexrelid = 'wf_legacy.jfoundry_workflow_task_status_timeout'::regclass
                    """);
            SchemaReport invalidIdxReport = inspector.inspect(admin, legacyTarget, def);
            assertThat(invalidIdxReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_TIMEOUT).orElseThrow().status())
                    .isEqualTo(RequirementStatus.CONFLICT);

            // 5. Read-only account with ZERO DDL/DML privileges inspects cleanly.
            st.execute("CREATE ROLE ro_inspector LOGIN PASSWORD 'ro_pass'");
            st.execute("GRANT USAGE ON SCHEMA wf_legacy TO ro_inspector");
            st.execute("GRANT SELECT ON ALL TABLES IN SCHEMA wf_legacy TO ro_inspector");
            try (Connection ro = DriverManager.getConnection(postgres.getJdbcUrl(), "ro_inspector", "ro_pass")) {
                SchemaReport roReport = inspector.inspect(ro, legacyTarget, def);
                assertThat(roReport.inspectionStatus()).isEqualTo(InspectionStatus.INSPECTED);
                assertThat(roReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STAGE_STATUS).orElseThrow().status())
                        .isEqualTo(RequirementStatus.SATISFIED);
            }

            // 6. Unknown / non-existent schema and inaccessible schema -> INCOMPLETE + UNKNOWN, never MISSING.
            SchemaReport missingSchemaReport = inspector.inspect(
                    admin, new SchemaTarget("ghost", null, "does_not_exist", "jfoundry_", null, true), def);
            assertThat(missingSchemaReport.inspectionStatus()).isEqualTo(InspectionStatus.INCOMPLETE);
            assertThat(missingSchemaReport.unknownCount()).isEqualTo(def.requirements().size());
            assertThat(SchemaPlanner.plan(def, missingSchemaReport, SchemaPolicy.of(MigrationMode.AUTO, false))
                    .executableSteps()).isEmpty();

            st.execute("CREATE SCHEMA secret_ns");
            try (Connection ro = DriverManager.getConnection(postgres.getJdbcUrl(), "ro_inspector", "ro_pass")) {
                SchemaReport noPrivReport = inspector.inspect(
                        ro, new SchemaTarget("secret", null, "secret_ns", "jfoundry_", null, true), def);
                assertThat(noPrivReport.inspectionStatus()).isEqualTo(InspectionStatus.INCOMPLETE);
                assertThat(noPrivReport.unknownCount()).isEqualTo(def.requirements().size());
                assertThat(SchemaPlanner.verify(noPrivReport, SchemaPolicy.defaults()).allowStartup()).isFalse();
            }

            // 7. Prefix isolation + all four capabilities on PostgreSQL.
            st.execute("CREATE SCHEMA multi_prefix");
            st.execute("SET search_path TO multi_prefix");
            installFull(st, def, "postgresql", "tenant_a_");
            installFull(st, OutboxSchemaContract.definition(), "postgresql", "tenant_a_");
            installFull(st, InboxSchemaContract.definition(), "common", "tenant_a_");
            installFull(st, IdempotencySchemaContract.definition(), "postgresql", "tenant_a_");

            for (SchemaDefinition capabilityDef : new SchemaDefinition[]{
                    def, OutboxSchemaContract.definition(), InboxSchemaContract.definition(),
                    IdempotencySchemaContract.definition()}) {
                SchemaReport tenantAReport = inspector.inspect(
                        admin, SchemaTarget.forTenant("a", null, "multi_prefix", "tenant_a_"), capabilityDef);
                assertThat(tenantAReport.isAllSatisfied())
                        .as("tenant_a_ %s should be fully satisfied", capabilityDef.capability()).isTrue();

                SchemaReport tenantBReport = inspector.inspect(
                        admin, SchemaTarget.forTenant("b", null, "multi_prefix", "tenant_b_"), capabilityDef);
                assertThat(tenantBReport.isAllSatisfied())
                        .as("tenant_b_ %s must be isolated from tenant_a_", capabilityDef.capability()).isFalse();
            }
        }
    }

    @Test
    void inspectsMySqlWorkflowIndexEquivalenceInvisibleSubPartReadOnlyAndPrefixes() throws Exception {
        var def = WorkflowSchemaContract.definition();
        ClassLoader cl = getClass().getClassLoader();
        String fullMySql = SqlScriptResources.loadAndVerify(def.fullCreateScriptFor("mysql").orElseThrow(), cl);

        try (Connection admin = DriverManager.getConnection(
                mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
             Statement st = admin.createStatement()) {

            // 1. Legacy 2.0.0 schema missing the three V002 task indexes.
            st.execute("CREATE DATABASE wf_legacy");
            st.execute("USE wf_legacy");
            for (String sql : SqlScriptResources.splitStatements(fullMySql)) {
                if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                    st.execute(sql);
                }
            }

            SchemaTarget legacyTarget = new SchemaTarget("mysql-legacy", "wf_legacy", null, "jfoundry_", null, true);
            SchemaReport legacyReport = inspector.inspect(admin, legacyTarget, def);
            assertThat(legacyReport.inspectionStatus()).isEqualTo(InspectionStatus.INSPECTED);
            assertThat(legacyReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STAGE_STATUS).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(legacyReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_LEASE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(legacyReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_TIMEOUT).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(SchemaPlanner.plan(def, legacyReport, SchemaPolicy.of(MigrationMode.AUTO, false))
                    .executableSteps()).hasSize(3);

            // 2. Differently-named equivalent index, wrong order, prefix-truncated (SUB_PART) index.
            st.execute("CREATE INDEX idx_alt_stage_status ON jfoundry_workflow_task (stage_id, task_status)");
            st.execute("CREATE INDEX idx_wrong_order ON jfoundry_workflow_task (lease_until, task_status)");
            st.execute("CREATE INDEX idx_subpart_timeout ON jfoundry_workflow_task (task_status(8), timeout_at)");

            SchemaReport partialReport = inspector.inspect(admin, legacyTarget, def);
            assertThat(partialReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STAGE_STATUS).orElseThrow().status())
                    .isEqualTo(RequirementStatus.SATISFIED);
            assertThat(partialReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_LEASE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);
            assertThat(partialReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_TIMEOUT).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);

            // 3. Invisible index -> CONFLICT (not valid for optimizer).
            st.execute("CREATE INDEX jfoundry_workflow_task_status_timeout "
                    + "ON jfoundry_workflow_task (task_status, timeout_at) INVISIBLE");
            SchemaReport invisibleReport = inspector.inspect(admin, legacyTarget, def);
            assertThat(invisibleReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_TIMEOUT).orElseThrow().status())
                    .isEqualTo(RequirementStatus.CONFLICT);

            // 4. Same-name incompatible index -> CONFLICT.
            st.execute("CREATE INDEX jfoundry_workflow_task_status_lease "
                    + "ON jfoundry_workflow_task (lease_until, task_status)");
            SchemaReport conflictReport = inspector.inspect(admin, legacyTarget, def);
            assertThat(conflictReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STATUS_LEASE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.CONFLICT);

            // 5. Read-only MySQL user (SELECT only) inspects cleanly; inaccessible database returns UNKNOWN.
            st.execute("CREATE USER 'ro_inspector'@'%' IDENTIFIED BY 'ro_pass'");
            st.execute("GRANT SELECT ON wf_legacy.* TO 'ro_inspector'@'%'");
            st.execute("FLUSH PRIVILEGES");
            String roUrl = mysql.getJdbcUrl().replace("/jfoundry", "/wf_legacy");
            try (Connection ro = DriverManager.getConnection(roUrl, "ro_inspector", "ro_pass")) {
                SchemaReport roReport = inspector.inspect(ro, legacyTarget, def);
                assertThat(roReport.inspectionStatus()).isEqualTo(InspectionStatus.INSPECTED);
                assertThat(roReport.finding(WorkflowSchemaContract.REQ_IDX_TASK_STAGE_STATUS).orElseThrow().status())
                        .isEqualTo(RequirementStatus.SATISFIED);

                SchemaReport noPrivReport = inspector.inspect(
                        ro, new SchemaTarget("missing-db", "nonexistent_db", null, "jfoundry_", null, true), def);
                assertThat(noPrivReport.inspectionStatus()).isEqualTo(InspectionStatus.INCOMPLETE);
                assertThat(noPrivReport.unknownCount()).isEqualTo(def.requirements().size());
                assertThat(SchemaPlanner.verify(noPrivReport, SchemaPolicy.defaults()).allowStartup()).isFalse();
            }

            // 6. Prefix isolation + all four capabilities on MySQL 8.0.
            st.execute("CREATE DATABASE multi_prefix");
            st.execute("USE multi_prefix");
            installFull(st, def, "mysql", "tenant_a_");
            installFull(st, OutboxSchemaContract.definition(), "mysql", "tenant_a_");
            installFull(st, InboxSchemaContract.definition(), "common", "tenant_a_");
            installFull(st, IdempotencySchemaContract.definition(), "mysql", "tenant_a_");

            for (SchemaDefinition capabilityDef : new SchemaDefinition[]{
                    def, OutboxSchemaContract.definition(), InboxSchemaContract.definition(),
                    IdempotencySchemaContract.definition()}) {
                SchemaReport tenantAReport = inspector.inspect(
                        admin, SchemaTarget.forTenant("a", "multi_prefix", null, "tenant_a_"), capabilityDef);
                assertThat(tenantAReport.isAllSatisfied())
                        .as("MySQL tenant_a_ %s should be fully satisfied", capabilityDef.capability()).isTrue();

                SchemaReport tenantBReport = inspector.inspect(
                        admin, SchemaTarget.forTenant("b", "multi_prefix", null, "tenant_b_"), capabilityDef);
                assertThat(tenantBReport.isAllSatisfied())
                        .as("MySQL tenant_b_ %s must be isolated from tenant_a_", capabilityDef.capability()).isFalse();
            }
        }
    }

    private static void installFull(Statement st, SchemaDefinition def, String dialect, String prefix) throws Exception {
        String raw = SqlScriptResources.loadAndVerify(
                def.fullCreateScriptFor(dialect).orElseThrow(), SchemaInspectionIT.class.getClassLoader());
        String rendered = SqlScriptResources.renderForPrefix(raw, prefix);
        for (String sql : SqlScriptResources.splitStatements(rendered)) {
            st.execute(sql);
        }
    }
}
