package io.huahill.jfoundry.integration.schema;

import io.huahill.jfoundry.infrastructure.idempotency.jdbc.IdempotencySchemaContract;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.InboxSchemaContract;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.OutboxSchemaContract;
import io.huahill.jfoundry.infrastructure.schema.JdbcSchemaInspector;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;
import io.huahill.jfoundry.infrastructure.schema.SchemaManager;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import io.huahill.jfoundry.infrastructure.schema.migrator.JdbcSchemaMigrator;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.WorkflowSchemaContract;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/// Real PostgreSQL 16 and MySQL 8.0 end-to-end tests for pure-JDBC schema migration, baseline
/// recognition, deferred recommended steps, drift detection, partial failure recovery, Flyway/manual
/// coexistence, multi-prefix isolation, and rolling-upgrade compatibility.
@Testcontainers
class SchemaMigrationIT {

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

    private final SchemaManager manager = new SchemaManager();
    private final JdbcSchemaInspector inspector = new JdbcSchemaInspector();

    @Test
    void exercisesFullMigrationLifecycleOnPostgreSql() throws Exception {
        DataSource ds = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        var migrator = new JdbcSchemaMigrator(ds);
        var wfDef = WorkflowSchemaContract.definition();

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            // 1. Empty database: AUTO_SAFE creates all four capabilities and never replays on restart.
            st.execute("CREATE SCHEMA empty_pg");
            SchemaTarget emptyTarget = new SchemaTarget("pg-empty", null, "empty_pg", "jfoundry_", null, true);
            for (SchemaDefinition def : new SchemaDefinition[]{
                    wfDef, OutboxSchemaContract.definition(), InboxSchemaContract.definition(),
                    IdempotencySchemaContract.definition()}) {
                var first = manager.run(ds, emptyTarget, def, SchemaPolicy.of(MigrationMode.AUTO_SAFE, true), migrator);
                assertThat(first.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
                assertThat(first.migrationOutcome()).isNotNull();
                assertThat(first.migrationOutcome().executedStepIds()).isNotEmpty();

                // Repeated startup executes zero DDL.
                var second = manager.run(ds, emptyTarget, def, SchemaPolicy.of(MigrationMode.AUTO, true), migrator);
                assertThat(second.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
                assertThat(second.migrationOutcome()).isNull();
            }

            // Missing migrator when AUTO is requested must fail with clear configuration error.
            assertThatIllegalStateException().isThrownBy(() ->
                    manager.run(ds, emptyTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO, false), null))
                    .withMessageContaining("jfoundry-schema-migrator-jdbc");

            // 2. Legacy 2.0.0 DB without history + deferred recommended steps + later AUTO catch-up.
            st.execute("CREATE SCHEMA legacy_pg");
            st.execute("SET search_path TO legacy_pg");
            installLegacy200Workflow(st, "postgresql");
            // User's own Flyway history & business table in same schema must never be touched.
            st.execute("CREATE TABLE flyway_schema_history (installed_rank INT PRIMARY KEY, version VARCHAR(50))");
            st.execute("INSERT INTO flyway_schema_history VALUES (1, '1.0.0')");
            st.execute("CREATE TABLE biz_orders (id VARCHAR(64) PRIMARY KEY)");

            SchemaTarget legacyTarget = new SchemaTarget("pg-legacy", null, "legacy_pg", "jfoundry_", null, true);
            // AUTO_SAFE defers EXPLICIT V002 indexes and does NOT create schema_history.
            var deferred = manager.run(ds, legacyTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO_SAFE, false), migrator);
            assertThat(deferred.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.WARN);
            assertThat(tableExistsPg(conn, "legacy_pg", "jfoundry_schema_history")).isFalse();

            // Switching to AUTO baselines V001 and executes all 3 V002 indexes online (CONCURRENTLY).
            var upgraded = manager.run(ds, legacyTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true), migrator);
            assertThat(upgraded.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
            assertThat(upgraded.migrationOutcome()).isNotNull();
            assertThat(upgraded.migrationOutcome().executedStepIds()).containsExactly(
                    WorkflowSchemaContract.STEP_V002_TASK_STAGE_STATUS,
                    WorkflowSchemaContract.STEP_V002_TASK_STATUS_LEASE,
                    WorkflowSchemaContract.STEP_V002_TASK_STATUS_TIMEOUT);

            // Verify user's Flyway history and business table were untouched.
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM legacy_pg.flyway_schema_history")) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(1);
            }
            assertThat(tableExistsPg(conn, "legacy_pg", "biz_orders")).isTrue();

            // 3. Checksum drift stops automatic writes and fails verification.
            st.execute("UPDATE legacy_pg.jfoundry_schema_history SET checksum = '" + "f".repeat(64) + "' "
                    + "WHERE step_id = '" + WorkflowSchemaContract.STEP_V002_TASK_STAGE_STATUS + "'");
            var driftOutcome = migrator.migrate(legacyTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true));
            assertThat(driftOutcome.executedStepIds()).isEmpty();
            assertThat(driftOutcome.finalReport().errors())
                    .anyMatch(e -> e.contains("checksum drift"));

            // 4. Partial migration (one differently-named index already present) + conflict recovery.
            st.execute("CREATE SCHEMA partial_pg");
            st.execute("SET search_path TO partial_pg");
            installLegacy200Workflow(st, "postgresql");
            // Step 1 already satisfied by differently-named equivalent index.
            st.execute("CREATE INDEX idx_custom_stage_status ON partial_pg.jfoundry_workflow_task (stage_id, task_status)");
            // Step 2 has a conflicting same-name index -> must NOT overwrite; Step 3 still runs cleanly!
            st.execute("CREATE INDEX jfoundry_workflow_task_status_lease ON partial_pg.jfoundry_workflow_task (lease_until, task_status)");

            SchemaTarget partialTarget = new SchemaTarget("pg-partial", null, "partial_pg", "jfoundry_", null, true);
            var partialRun = manager.run(ds, partialTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO, false), migrator);
            assertThat(partialRun.migrationOutcome()).isNotNull();
            assertThat(partialRun.migrationOutcome().executedStepIds())
                    .containsExactly(WorkflowSchemaContract.STEP_V002_TASK_STATUS_TIMEOUT);

            // DBA fixes conflict on step 2, next startup applies ONLY step 2 and reaches PASS!
            st.execute("DROP INDEX partial_pg.jfoundry_workflow_task_status_lease");
            var recovered = manager.run(ds, partialTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true), migrator);
            assertThat(recovered.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
            assertThat(recovered.migrationOutcome()).isNotNull();
            assertThat(recovered.migrationOutcome().executedStepIds())
                    .containsExactly(WorkflowSchemaContract.STEP_V002_TASK_STATUS_LEASE);

            // 5. Two prefixes / tenants in the same schema migrate independently without collision.
            st.execute("CREATE SCHEMA multi_tenant_pg");
            SchemaTarget tenantA = SchemaTarget.forTenant("a", null, "multi_tenant_pg", "tenant_a_");
            SchemaTarget tenantB = SchemaTarget.forTenant("b", null, "multi_tenant_pg", "tenant_b_");
            assertThat(manager.run(ds, tenantA, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true), migrator)
                    .verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
            assertThat(manager.run(ds, tenantB, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true), migrator)
                    .verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
            assertThat(inspector.inspect(ds, tenantA, wfDef).isAllSatisfied()).isTrue();
            assertThat(inspector.inspect(ds, tenantB, wfDef).isAllSatisfied()).isTrue();
        }
    }

    @Test
    void exercisesFullMigrationLifecycleOnMySql8() throws Exception {
        DataSource ds = new DriverManagerDataSource(
                mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        var migrator = new JdbcSchemaMigrator(ds);
        var wfDef = WorkflowSchemaContract.definition();

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            // 1. Empty database: AUTO_SAFE creates all four capabilities cleanly.
            st.execute("CREATE DATABASE empty_mysql");
            SchemaTarget emptyTarget = new SchemaTarget("mysql-empty", "empty_mysql", null, "jfoundry_", null, true);
            for (SchemaDefinition def : new SchemaDefinition[]{
                    wfDef, OutboxSchemaContract.definition(), InboxSchemaContract.definition(),
                    IdempotencySchemaContract.definition()}) {
                var first = manager.run(ds, emptyTarget, def, SchemaPolicy.of(MigrationMode.AUTO_SAFE, true), migrator);
                assertThat(first.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
                assertThat(first.migrationOutcome()).isNotNull();
                assertThat(first.migrationOutcome().executedStepIds()).isNotEmpty();

                var second = manager.run(ds, emptyTarget, def, SchemaPolicy.of(MigrationMode.AUTO, true), migrator);
                assertThat(second.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
                assertThat(second.migrationOutcome()).isNull();
            }

            // 2. Legacy 2.0.0 MySQL DB -> AUTO applies all 3 online V002 indexes (ALGORITHM=INPLACE, LOCK=NONE).
            st.execute("CREATE DATABASE legacy_mysql");
            st.execute("USE legacy_mysql");
            installLegacy200Workflow(st, "mysql");

            SchemaTarget legacyTarget = new SchemaTarget("mysql-legacy", "legacy_mysql", null, "jfoundry_", null, true);
            var deferred = manager.run(ds, legacyTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO_SAFE, false), migrator);
            assertThat(deferred.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.WARN);

            var upgraded = manager.run(ds, legacyTarget, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true), migrator);
            assertThat(upgraded.verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
            assertThat(upgraded.migrationOutcome()).isNotNull();
            assertThat(upgraded.migrationOutcome().executedStepIds()).containsExactly(
                    WorkflowSchemaContract.STEP_V002_TASK_STAGE_STATUS,
                    WorkflowSchemaContract.STEP_V002_TASK_STATUS_LEASE,
                    WorkflowSchemaContract.STEP_V002_TASK_STATUS_TIMEOUT);

            // 3. Rolling upgrade check: 2.0.0-style query works seamlessly on expanded V002 table.
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM legacy_mysql.jfoundry_workflow_task")) {
                rs.next();
                assertThat(rs.getInt(1)).isZero();
            }

            // 4. Two prefixes in the same MySQL database.
            st.execute("CREATE DATABASE multi_tenant_mysql");
            SchemaTarget tenantA = SchemaTarget.forTenant("a", "multi_tenant_mysql", null, "tenant_a_");
            SchemaTarget tenantB = SchemaTarget.forTenant("b", "multi_tenant_mysql", null, "tenant_b_");
            assertThat(manager.run(ds, tenantA, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true), migrator)
                    .verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
            assertThat(manager.run(ds, tenantB, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true), migrator)
                    .verification().verdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
        }
    }

    private static void installLegacy200Workflow(Statement st, String dialect) throws Exception {
        var wfDef = WorkflowSchemaContract.definition();
        String fullSql = SqlScriptResources.loadAndVerify(
                wfDef.fullCreateScriptFor(dialect).orElseThrow(), SchemaMigrationIT.class.getClassLoader());
        for (String sql : SqlScriptResources.splitStatements(fullSql)) {
            if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                st.execute(sql);
            }
        }
    }

    private static boolean tableExistsPg(Connection conn, String schema, String table) throws Exception {
        try (var ps = conn.prepareStatement("""
                SELECT 1 FROM pg_catalog.pg_class c
                  JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
                 WHERE n.nspname = ? AND lower(c.relname) = lower(?) AND c.relkind IN ('r', 'p')
                """)) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
}
