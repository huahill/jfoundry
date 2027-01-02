package io.huahill.jfoundry.integration.schema;

import io.huahill.jfoundry.application.messaging.MessageSender;
import io.huahill.jfoundry.application.messaging.SendResult;
import io.huahill.jfoundry.application.outbox.JdkOutboxWorker;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.autoconfigure.outbox.dispatcher.OutboxDispatcherAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxJdbcAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.schema.SchemaAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.schema.SchemaStartupVerifier;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaValidationException;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.WorkflowSchemaContract;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceInitializationAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/// Verifies Spring Boot schema startup ordering, failure blocking before background workers start,
/// and zero database connections when no framework storage capability is active.
class SchemaStartupTest {

    private final ApplicationContextRunner outboxRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    DataSourceAutoConfiguration.class,
                    DataSourceInitializationAutoConfiguration.class,
                    OutboxJdbcAutoConfiguration.class,
                    OutboxDispatcherAutoConfiguration.class,
                    SchemaAutoConfiguration.class))
            .withClassLoader(new FilteredClassLoader("io.huahill.jfoundry.infrastructure.schema.migrator"));

    @Test
    void applicationSqlInitCompletesBeforeFrameworkCheckAndWorkerStart() {
        String dbName = "schema-startup-order-" + UUID.randomUUID();
        outboxRunner.withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class))
                .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                .withBean(MessageSender.class, () -> message -> SendResult.ok())
                .withPropertyValues(
                        "spring.datasource.url=jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                        "spring.sql.init.mode=always",
                        "spring.sql.init.schema-locations=classpath:jfoundry/sql/outbox/postgresql/create_outbox_message.sql",
                        "jfoundry.outbox.dispatcher.enabled=true",
                        "jfoundry.schema.validation.fail-on-recommended=true"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(SchemaStartupVerifier.class);
                    assertThat(context).hasSingleBean(JdkOutboxWorker.class);
                    var registry = context.getBean(SchemaStatusRegistry.class);
                    assertThat(registry.overallVerdict()).isEqualTo(SchemaVerificationResult.Verdict.PASS);
                });
    }

    @Test
    void blocksStartupAndPreventsOutboxWorkerFromStartingWhenRequiredTablesAreMissing() {
        String dbName = "schema-startup-fail-" + UUID.randomUUID();
        outboxRunner.withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class))
                .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                .withBean(MessageSender.class, () -> message -> SendResult.ok())
                .withPropertyValues(
                        "spring.datasource.url=jdbc:h2:mem:" + dbName + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
                        "spring.sql.init.mode=never",
                        "jfoundry.outbox.dispatcher.enabled=true"
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(SchemaValidationException.class);
                });
    }

    @Test
    void opensNoDatabaseConnectionWhenNoStorageCapabilityIsEnabled() {
        DataSource dataSource = mock(DataSource.class);
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SchemaAutoConfiguration.class))
                .withBean(DataSource.class, () -> dataSource)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(SchemaStartupVerifier.class);
                    verifyNoInteractions(dataSource);
                });
    }

    @Test
    void allowsStartupWithPersistentWarningOnLegacy200SchemaAndBlocksInStrictMode() throws Exception {
        String url = "jdbc:h2:mem:schema-legacy-" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        var ds = new DriverManagerDataSource(url);
        var wfDef = WorkflowSchemaContract.definition();
        String rawPg = SqlScriptResources.loadAndVerify(
                wfDef.fullCreateScriptFor("postgresql").orElseThrow(), getClass().getClassLoader());
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            for (String sql : SqlScriptResources.splitStatements(rawPg)) {
                if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                    st.execute(sql);
                }
            }
        }

        var workflowRunner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SchemaAutoConfiguration.class))
                .withClassLoader(new FilteredClassLoader("io.huahill.jfoundry.infrastructure.schema.migrator"))
                .withBean(DataSource.class, () -> ds)
                .withBean(JdbcWorkflowStore.class, () -> new JdbcWorkflowStore(mock(JdbcConnectionAccess.class)));

        workflowRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(SchemaStatusRegistry.class).overallVerdict())
                    .isEqualTo(SchemaVerificationResult.Verdict.WARN);
        });

        workflowRunner.withPropertyValues("jfoundry.schema.validation.fail-on-recommended=true")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(SchemaValidationException.class);
                });
    }
}
