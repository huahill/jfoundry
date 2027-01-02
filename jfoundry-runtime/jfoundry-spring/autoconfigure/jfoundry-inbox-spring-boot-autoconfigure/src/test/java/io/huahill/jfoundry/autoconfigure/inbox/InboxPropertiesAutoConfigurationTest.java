package io.huahill.jfoundry.autoconfigure.inbox;

import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class InboxPropertiesAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(InboxJdbcAutoConfiguration.class))
            .withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class));

    @Test
    void bindsUnifiedSchemaTablePrefix() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(JdbcInboxMessageStore.class);
            assertThat(context.getBean(JdbcInboxMessageStore.class).tablePrefix()).isEqualTo("jfoundry_");
            assertThat(context.getBean(JdbcInboxMessageStore.class).tableName()).isEqualTo("jfoundry_inbox_message");
        });

        runner.withPropertyValues("jfoundry.schema.table-prefix=ci_").run(context -> {
            assertThat(context).hasSingleBean(JdbcInboxMessageStore.class);
            assertThat(context.getBean(JdbcInboxMessageStore.class).tablePrefix()).isEqualTo("ci_");
            assertThat(context.getBean(JdbcInboxMessageStore.class).tableName()).isEqualTo("ci_inbox_message");
        });
    }

    @Test
    void rejectsInvalidUnifiedPrefixAndRemovedInboxKeys() {
        runner.withPropertyValues("jfoundry.schema.table-prefix=bad-prefix").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });

        runner.withPropertyValues("jfoundry.inbox.table-prefix=ci_").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .hasStackTraceContaining("jfoundry.schema.table-prefix");
        });

        runner.withPropertyValues("jfoundry.inbox.table-name=custom_inbox").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .hasStackTraceContaining("jfoundry.schema.table-prefix");
        });

        runner.withPropertyValues("jfoundry.inbox.unknown-flag=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalArgumentException.class);
        });
    }
}
