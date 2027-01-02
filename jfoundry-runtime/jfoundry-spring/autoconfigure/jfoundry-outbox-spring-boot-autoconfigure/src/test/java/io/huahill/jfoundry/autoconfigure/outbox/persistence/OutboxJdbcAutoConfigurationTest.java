package io.huahill.jfoundry.autoconfigure.outbox.persistence;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.Mockito.mock;

class OutboxJdbcAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OutboxJdbcAutoConfiguration.class))
            .withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class));

    @Test
    void rejectsInvalidTablePrefixesBeforeAccessingAnyConnection() {
        var access = mock(JdbcConnectionAccess.class);
        assertThatIllegalArgumentException().isThrownBy(() -> new JdbcOutboxMessageStore(access, "invalid prefix"));
    }

    @Test
    void bindsUnifiedSchemaTablePrefixAndRejectsRemovedOutboxKeys() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(JdbcOutboxMessageStore.class);
            assertThat(context.getBean(JdbcOutboxMessageStore.class).tablePrefix()).isEqualTo("jfoundry_");
            assertThat(context.getBean(JdbcOutboxMessageStore.class).tableName()).isEqualTo("jfoundry_outbox_message");
        });

        runner.withPropertyValues("jfoundry.schema.table-prefix=ci_").run(context -> {
            assertThat(context).hasSingleBean(JdbcOutboxMessageStore.class);
            assertThat(context.getBean(JdbcOutboxMessageStore.class).tablePrefix()).isEqualTo("ci_");
            assertThat(context.getBean(JdbcOutboxMessageStore.class).tableName()).isEqualTo("ci_outbox_message");
        });

        runner.withPropertyValues("jfoundry.schema.table-prefix=bad-prefix").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });

        for (String removed : new String[]{"jfoundry.outbox.table-prefix=ci_", "jfoundry.outbox.table-name=legacy_outbox"}) {
            runner.withPropertyValues(removed).run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(IllegalArgumentException.class)
                        .hasStackTraceContaining("jfoundry.schema.table-prefix");
            });
        }
    }
}
