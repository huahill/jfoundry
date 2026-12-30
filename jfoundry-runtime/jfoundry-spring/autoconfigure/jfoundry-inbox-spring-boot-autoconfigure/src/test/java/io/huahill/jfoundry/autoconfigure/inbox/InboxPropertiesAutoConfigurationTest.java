package io.huahill.jfoundry.autoconfigure.inbox;

import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class InboxPropertiesAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(InboxJdbcAutoConfiguration.class))
            .withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class));

    @Test
    void bindsDefaultAndCustomTablePrefix() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(JdbcInboxMessageStore.class);
            assertThat(context.getBean(JdbcInboxMessageStore.class).tablePrefix()).isEqualTo("jfoundry_");
            assertThat(context.getBean(JdbcInboxMessageStore.class).tableName()).isEqualTo("jfoundry_inbox_message");
        });

        runner.withPropertyValues("jfoundry.inbox.table-prefix=ci_").run(context -> {
            assertThat(context).hasSingleBean(JdbcInboxMessageStore.class);
            assertThat(context.getBean(JdbcInboxMessageStore.class).tablePrefix()).isEqualTo("ci_");
            assertThat(context.getBean(JdbcInboxMessageStore.class).tableName()).isEqualTo("ci_inbox_message");
        });
    }

    @Test
    void rejectsInvalidPrefixAndUnknownKeys() {
        runner.withPropertyValues("jfoundry.inbox.table-prefix=bad-prefix").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(BindValidationException.class);
        });

        runner.withPropertyValues("jfoundry.inbox.table-name=custom_inbox").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(UnboundConfigurationPropertiesException.class);
        });
    }

    @Test
    void shipsGeneratedSpringConfigurationMetadata() throws IOException {
        try (InputStream stream = InboxJdbcAutoConfiguration.class.getClassLoader()
                .getResourceAsStream("META-INF/spring-configuration-metadata.json")) {
            assertThat(stream).as("META-INF/spring-configuration-metadata.json").isNotNull();
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(json)
                    .contains("\"name\": \"jfoundry.inbox\"")
                    .contains("\"name\": \"jfoundry.inbox.table-prefix\"");
        }
    }
}
