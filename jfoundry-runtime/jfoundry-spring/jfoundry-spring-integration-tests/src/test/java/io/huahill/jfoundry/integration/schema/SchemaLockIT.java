package io.huahill.jfoundry.integration.schema;

import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaMigrator;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import io.huahill.jfoundry.infrastructure.schema.migrator.JdbcSchemaLock;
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
import java.sql.Statement;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/// Proves cross-instance database-scoped mutual exclusion and lock-timeout safety on both
/// PostgreSQL 16 (pg_advisory_lock) and MySQL 8.0 (GET_LOCK), including distinct datasource aliases
/// targeting the same physical tables.
@Testcontainers
class SchemaLockIT {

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

    @Test
    void serializesTwoConcurrentInstancesAcrossAliasesAndRespectsTimeoutOnPostgreSql() throws Exception {
        DataSource ds = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        var wfDef = WorkflowSchemaContract.definition();

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE SCHEMA lock_pg");
            st.execute("SET search_path TO lock_pg");
            String fullSql = SqlScriptResources.loadAndVerify(
                    wfDef.fullCreateScriptFor("postgresql").orElseThrow(), getClass().getClassLoader());
            for (String sql : SqlScriptResources.splitStatements(fullSql)) {
                if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                    st.execute(sql);
                }
            }
        }

        // Two distinct datasource aliases / targetIds targeting the exact same physical schema & prefix.
        SchemaTarget aliasA = new SchemaTarget("instance-a-ds", null, "lock_pg", "jfoundry_", null, true);
        SchemaTarget aliasB = new SchemaTarget("instance-b-ds", null, "lock_pg", "jfoundry_", null, true);

        runConcurrentRaceAndAssertSingleExecutor(ds, aliasA, aliasB);

        // External lock held -> migrator times out without bypassing lock and runs zero DDL.
        try (var heldLock = JdbcSchemaLock.tryAcquire(ds, aliasA, Duration.ofSeconds(5)).orElseThrow()) {
            var shortTimeoutMigrator = new JdbcSchemaMigrator(ds, Duration.ofMillis(400), Duration.ofSeconds(30));
            var outcome = shortTimeoutMigrator.migrate(aliasB, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true));
            assertThat(outcome.lockTimedOut()).isTrue();
            assertThat(outcome.executedStepIds()).isEmpty();
            assertThat(outcome.finalReport().errors()).anyMatch(e -> e.contains("Timed out waiting"));
        }
    }

    @Test
    void serializesTwoConcurrentInstancesAcrossAliasesAndRespectsTimeoutOnMySql8() throws Exception {
        DataSource ds = new DriverManagerDataSource(
                mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
        var wfDef = WorkflowSchemaContract.definition();

        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute("CREATE DATABASE lock_mysql");
            st.execute("USE lock_mysql");
            String fullSql = SqlScriptResources.loadAndVerify(
                    wfDef.fullCreateScriptFor("mysql").orElseThrow(), getClass().getClassLoader());
            for (String sql : SqlScriptResources.splitStatements(fullSql)) {
                if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                    st.execute(sql);
                }
            }
        }

        SchemaTarget aliasA = new SchemaTarget("instance-a-ds", "lock_mysql", null, "jfoundry_", null, true);
        SchemaTarget aliasB = new SchemaTarget("instance-b-ds", "lock_mysql", null, "jfoundry_", null, true);

        runConcurrentRaceAndAssertSingleExecutor(ds, aliasA, aliasB);

        try (var heldLock = JdbcSchemaLock.tryAcquire(ds, aliasA, Duration.ofSeconds(5)).orElseThrow()) {
            var shortTimeoutMigrator = new JdbcSchemaMigrator(ds, Duration.ofSeconds(1), Duration.ofSeconds(30));
            var outcome = shortTimeoutMigrator.migrate(aliasB, wfDef, SchemaPolicy.of(MigrationMode.AUTO, true));
            assertThat(outcome.lockTimedOut()).isTrue();
            assertThat(outcome.executedStepIds()).isEmpty();
        }
    }

    private static void runConcurrentRaceAndAssertSingleExecutor(DataSource ds,
                                                                 SchemaTarget aliasA,
                                                                 SchemaTarget aliasB) throws Exception {
        var wfDef = WorkflowSchemaContract.definition();
        var policy = SchemaPolicy.of(MigrationMode.AUTO, true);
        var startGate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<SchemaMigrator.MigrationOutcome> f1 = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return new JdbcSchemaMigrator(ds).migrate(aliasA, wfDef, policy);
            });
            Future<SchemaMigrator.MigrationOutcome> f2 = pool.submit(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                return new JdbcSchemaMigrator(ds).migrate(aliasB, wfDef, policy);
            });
            startGate.countDown();

            var o1 = f1.get(60, TimeUnit.SECONDS);
            var o2 = f2.get(60, TimeUnit.SECONDS);

            assertThat(o1.failedStepIds()).isEmpty();
            assertThat(o2.failedStepIds()).isEmpty();
            assertThat(o1.finalReport().isAllSatisfied()).isTrue();
            assertThat(o2.finalReport().isAllSatisfied()).isTrue();

            // Across both racing instances, each of the 3 V002 steps executed at most once (total == 3).
            int totalExecuted = o1.executedStepIds().size() + o2.executedStepIds().size();
            assertThat(totalExecuted).isEqualTo(3);
            assertThat(List.of(o1.executedStepIds().size(), o2.executedStepIds().size()))
                    .containsExactlyInAnyOrder(3, 0);
        } finally {
            pool.shutdownNow();
        }
    }
}
