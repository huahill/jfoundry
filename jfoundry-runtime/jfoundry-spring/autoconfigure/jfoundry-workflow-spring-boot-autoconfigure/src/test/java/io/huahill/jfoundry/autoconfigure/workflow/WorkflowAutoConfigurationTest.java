package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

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
                    assertThat(context).hasSingleBean(WorkflowEngine.class).hasSingleBean(Handlers.class);
                    assertThat(context).doesNotHaveBean(WorkflowRuntime.class);
                });
    }
}
