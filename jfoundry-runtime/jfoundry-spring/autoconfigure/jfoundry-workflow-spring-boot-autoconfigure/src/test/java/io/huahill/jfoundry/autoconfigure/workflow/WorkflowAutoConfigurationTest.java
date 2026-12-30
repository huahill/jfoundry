package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.Handlers;
import io.huahill.jfoundry.application.workflow.WorkflowEngine;
import io.huahill.jfoundry.application.workflow.WorkflowRuntime;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindException;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class WorkflowAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WorkflowAutoConfiguration.class));

    @Test
    void requiresStoreAndTransactionsWithoutStartingAnUnconfiguredWorker() {
        runner.run(context -> assertThat(context).doesNotHaveBean(WorkflowEngine.class));
        runner.withBean(WorkflowStore.class, () -> mock(WorkflowStore.class))
                .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                .run(context -> {
                    assertThat(context)
                            .hasSingleBean(WorkflowProperties.class)
                            .hasSingleBean(WorkflowEngine.class)
                            .hasSingleBean(Handlers.class);
                    assertThat(context).doesNotHaveBean(WorkflowRuntime.class);

                    var properties = context.getBean(WorkflowProperties.class);
                    assertThat(properties.getTablePrefix()).isEqualTo("jfoundry_");
                    assertThat(properties.getLease()).isEqualTo(Duration.ofSeconds(60));
                    assertThat(properties.getWorker().isEnabled()).isFalse();
                    assertThat(properties.getWorker().getCapacity()).isEqualTo(4);
                    assertThat(properties.getWorker().getInterval()).isEqualTo(Duration.ofSeconds(1));
                });
    }

    @Test
    void bindsCustomWorkflowAndWorkerProperties() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        WorkflowJdbcAutoConfiguration.class,
                        WorkflowAutoConfiguration.class))
                .withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class))
                .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                .withPropertyValues(
                        "jfoundry.workflow.table-prefix=ci_",
                        "jfoundry.workflow.lease=2m",
                        "jfoundry.workflow.worker.enabled=true",
                        "jfoundry.workflow.worker.capacity=8",
                        "jfoundry.workflow.worker.interval=250ms")
                .run(context -> {
                    assertThat(context)
                            .hasNotFailed()
                            .hasSingleBean(JdbcWorkflowStore.class)
                            .hasSingleBean(WorkflowEngine.class)
                            .hasSingleBean(WorkflowRuntime.class);

                    var properties = context.getBean(WorkflowProperties.class);
                    assertThat(properties.getTablePrefix()).isEqualTo("ci_");
                    assertThat(properties.getLease()).isEqualTo(Duration.ofMinutes(2));
                    assertThat(properties.getWorker().isEnabled()).isTrue();
                    assertThat(properties.getWorker().getCapacity()).isEqualTo(8);
                    assertThat(properties.getWorker().getInterval()).isEqualTo(Duration.ofMillis(250));
                    assertThat(ReflectionTestUtils.getField(context.getBean(JdbcWorkflowStore.class), "prefix"))
                            .isEqualTo("ci_");
                    assertThat(ReflectionTestUtils.getField(context.getBean(WorkflowEngine.class), "lease"))
                            .isEqualTo(Duration.ofMinutes(2));
                    assertThat(ReflectionTestUtils.getField(context.getBean(WorkflowRuntime.class), "capacity"))
                            .isEqualTo(8);
                });
    }

    @Test
    void failsFastOnInvalidPropertyValues() {
        String[][] invalidCases = {
                {"jfoundry.workflow.table-prefix=123_bad"},
                {"jfoundry.workflow.table-prefix=bad-prefix"},
                {"jfoundry.workflow.table-prefix=" + "a".repeat(31)},
                {"jfoundry.workflow.lease=0s"},
                {"jfoundry.workflow.lease=-5s"},
                {"jfoundry.workflow.worker.capacity=0"},
                {"jfoundry.workflow.worker.capacity=-2"},
                {"jfoundry.workflow.worker.interval=0ms"},
                {"jfoundry.workflow.worker.interval=-1s"},
                {"jfoundry.workflow.worker.interval=500ns"}
        };

        for (String[] properties : invalidCases) {
            runner.withBean(WorkflowStore.class, () -> mock(WorkflowStore.class))
                    .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                    .withPropertyValues(properties)
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure())
                                .hasRootCauseInstanceOf(BindValidationException.class);
                    });
        }
    }

    @Test
    void failsFastOnMisconfiguredFlatOrUnknownWorkflowKeys() {
        String[] misconfiguredKeys = {
                "jfoundry.workflow.worker-enabled=true",
                "jfoundry.workflow.worker-capacity=8",
                "jfoundry.workflow.worker-interval=2s",
                "jfoundry.workflow.lease-duration=30s",
                "jfoundry.workflow.worker.poll-interval=1s"
        };

        for (String property : misconfiguredKeys) {
            runner.withBean(WorkflowStore.class, () -> mock(WorkflowStore.class))
                    .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                    .withPropertyValues(property)
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure())
                                .hasCauseInstanceOf(ConfigurationPropertiesBindException.class)
                                .hasRootCauseInstanceOf(UnboundConfigurationPropertiesException.class);
                    });
        }
    }

    @Test
    void shipsGeneratedSpringConfigurationMetadataWithAllWorkflowProperties() throws IOException {
        try (InputStream stream = WorkflowAutoConfiguration.class.getClassLoader()
                .getResourceAsStream("META-INF/spring-configuration-metadata.json")) {
            assertThat(stream).as("META-INF/spring-configuration-metadata.json").isNotNull();
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(json)
                    .contains("\"name\": \"jfoundry.workflow\"")
                    .contains("\"name\": \"jfoundry.workflow.worker\"")
                    .contains("\"name\": \"jfoundry.workflow.table-prefix\"")
                    .contains("\"name\": \"jfoundry.workflow.lease\"")
                    .contains("\"name\": \"jfoundry.workflow.worker.enabled\"")
                    .contains("\"name\": \"jfoundry.workflow.worker.capacity\"")
                    .contains("\"name\": \"jfoundry.workflow.worker.interval\"");
        }
    }
}
