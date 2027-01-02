package io.huahill.jfoundry.autoconfigure.inbox;

import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.schema.SchemaProperties;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;

import java.util.List;

@AutoConfiguration(after = {MybatisPlusConnectionAutoConfiguration.class, JpaConnectionAutoConfiguration.class})
@ConditionalOnClass(JdbcInboxMessageStore.class)
@ConditionalOnBean(JdbcConnectionAccess.class)
@EnableConfigurationProperties(SchemaProperties.class)
public class InboxJdbcAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(InboxMessageStore.class)
    public JdbcInboxMessageStore inboxStore(JdbcConnectionAccess access,
                                            SchemaProperties schemaProperties,
                                            Environment environment) {
        rejectRemovedAndUnknownProperties(environment);
        return new JdbcInboxMessageStore(access, schemaProperties.getTablePrefix());
    }

    private static void rejectRemovedAndUnknownProperties(Environment environment) {
        for (String removed : List.of("jfoundry.inbox.table-prefix", "jfoundry.inbox.table-name")) {
            if (environment.containsProperty(removed)) {
                throw new IllegalArgumentException(
                        removed + " has been removed; configure jfoundry.schema.table-prefix instead");
            }
        }
        if (environment instanceof ConfigurableEnvironment configurable) {
            for (PropertySource<?> source : configurable.getPropertySources()) {
                if (source instanceof EnumerablePropertySource<?> enumerable) {
                    for (String name : enumerable.getPropertyNames()) {
                        if (name.startsWith("jfoundry.inbox.")) {
                            throw new IllegalArgumentException("Unknown inbox configuration property: " + name);
                        }
                    }
                }
            }
        }
    }
}
