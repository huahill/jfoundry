package io.huahill.jfoundry.autoconfigure.schema;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.SchemaCapabilities;
import io.huahill.jfoundry.infrastructure.schema.SchemaStatusRegistry;
import io.huahill.jfoundry.infrastructure.schema.SchemaValidationException;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.WorkflowSchemaContract;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class SchemaAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SchemaAutoConfiguration.class))
            .withClassLoader(new FilteredClassLoader("io.huahill.jfoundry.infrastructure.schema.migrator"));

    @Test
    void doesNotTouchDatabaseWhenNoFrameworkStoreIsEnabled() {
        DataSource dataSource = mock(DataSource.class);
        runner.withBean(DataSource.class, () -> dataSource)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(SchemaStartupVerifier.class);
                    verifyNoInteractions(dataSource);
                });
    }

    @Test
    void rejectsUnknownKeysInvalidModesAndPolicyWideningOverrides() {
        runner.withPropertyValues("jfoundry.schema.migration.mode=VALIDATE").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
        runner.withPropertyValues("jfoundry.schema.unknown-flag=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(UnboundConfigurationPropertiesException.class);
        });
        runner.withPropertyValues(
                "jfoundry.schema.migration.mode=MANUAL",
                "jfoundry.schema.capabilities.workflow.migration.mode=AUTO").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @Test
    void warnsOnLegacy200WorkflowInDefaultModeFailsInStrictModeAndReportsHealthAndMetrics() throws Exception {
        DataSource ds = createLegacy200WorkflowH2();
        var store = new JdbcWorkflowStore(dummyAccess());

        // 1. Default MANUAL + fail-on-recommended=false -> WARN, startup succeeds, health stays UP with warnings.
        runner.withBean(DataSource.class, () -> ds)
                .withBean(JdbcWorkflowStore.class, () -> store)
                .withBean(SimpleMeterRegistry.class, SimpleMeterRegistry::new)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var registry = context.getBean(SchemaStatusRegistry.class);
                    assertThat(registry.overallVerdict()).isEqualTo(SchemaVerificationResult.Verdict.WARN);
                    assertThat(registry.missingRecommendedCount(SchemaCapabilities.WORKFLOW)).isEqualTo(3);

                    var health = context.getBean("jfoundrySchemaHealthIndicator", HealthIndicator.class).health();
                    assertThat(health.getStatus()).isEqualTo(Status.UP);
                    assertThat(health.getDetails().get("verdict")).isEqualTo("WARN");

                    var meters = context.getBean(SimpleMeterRegistry.class);
                    context.getBean("jfoundrySchemaMeterBinder", io.micrometer.core.instrument.binder.MeterBinder.class)
                            .bindTo(meters);
                    assertThat(meters.get("jfoundry.schema.missing.recommended")
                            .tag("capability", SchemaCapabilities.WORKFLOW).gauge().value()).isEqualTo(3.0);
                    assertThat(meters.get("jfoundry.schema.missing.required")
                            .tag("capability", SchemaCapabilities.WORKFLOW).gauge().value()).isEqualTo(0.0);
                });

        // 2. Strict mode -> startup FAILS with SchemaValidationException.
        runner.withBean(DataSource.class, () -> ds)
                .withBean(JdbcWorkflowStore.class, () -> store)
                .withPropertyValues("jfoundry.schema.validation.fail-on-recommended=true")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(SchemaValidationException.class);
                });

        // 3. AUTO mode without jfoundry-schema-migrator-jdbc on classpath -> clear configuration error.
        runner.withBean(DataSource.class, () -> ds)
                .withBean(JdbcWorkflowStore.class, () -> store)
                .withPropertyValues("jfoundry.schema.migration.mode=AUTO")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalStateException.class)
                            .hasStackTraceContaining("jfoundry-schema-migrator-jdbc");
                });
    }

    @Test
    void shipsGeneratedSpringConfigurationMetadata() throws IOException {
        try (InputStream stream = SchemaAutoConfiguration.class.getClassLoader()
                .getResourceAsStream("META-INF/spring-configuration-metadata.json")) {
            assertThat(stream).as("META-INF/spring-configuration-metadata.json").isNotNull();
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(json)
                    .contains("\"name\": \"jfoundry.schema\"")
                    .contains("\"name\": \"jfoundry.schema.migration.mode\"")
                    .contains("\"name\": \"jfoundry.schema.validation.fail-on-recommended\"")
                    .contains("\"name\": \"jfoundry.schema.table-prefix\"");
        }
    }

    private static DataSource createLegacy200WorkflowH2() throws Exception {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        var ds = new DriverManagerDataSource(url);
        var def = WorkflowSchemaContract.definition();
        String rawPg = SqlScriptResources.loadAndVerify(
                def.fullCreateScriptFor("postgresql").orElseThrow(), SchemaAutoConfigurationTest.class.getClassLoader());
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            for (String sql : SqlScriptResources.splitStatements(rawPg)) {
                if (!sql.startsWith("CREATE INDEX jfoundry_workflow_task_")) {
                    st.execute(sql);
                }
            }
        }
        return ds;
    }

    private static JdbcConnectionAccess dummyAccess() {
        return new JdbcConnectionAccess() {
            @Override
            public <T> T connected(java.util.function.Function<Connection, T> action) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
