package io.huahill.jfoundry.autoconfigure.outbox.persistence;

import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.schema.SchemaProperties;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import java.util.List;

@AutoConfiguration(after = {MybatisPlusConnectionAutoConfiguration.class, JpaConnectionAutoConfiguration.class})
@ConditionalOnClass(JdbcOutboxMessageStore.class)
@ConditionalOnBean(JdbcConnectionAccess.class)
@EnableConfigurationProperties(SchemaProperties.class)
public class OutboxJdbcAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(OutboxMessageStore.class)
    public JdbcOutboxMessageStore outboxStore(JdbcConnectionAccess access,
                                              SchemaProperties schemaProperties,
                                              Environment environment) {
        for (String removed : List.of("jfoundry.outbox.table-prefix", "jfoundry.outbox.table-name")) {
            if (environment.containsProperty(removed)) {
                throw new IllegalArgumentException(
                        removed + " has been removed; configure jfoundry.schema.table-prefix instead");
            }
        }
        return new JdbcOutboxMessageStore(access, schemaProperties.getTablePrefix());
    }
}
