package io.huahill.jfoundry.autoconfigure.outbox.persistence;

import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import io.huahill.jfoundry.autoconfigure.outbox.JfoundryOutboxProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@AutoConfiguration(after = {MybatisPlusConnectionAutoConfiguration.class, JpaConnectionAutoConfiguration.class})
@ConditionalOnClass(JdbcOutboxMessageStore.class)
@ConditionalOnBean(JdbcConnectionAccess.class)
@EnableConfigurationProperties(JfoundryOutboxProperties.class)
public class OutboxJdbcAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(OutboxMessageStore.class)
    public JdbcOutboxMessageStore outboxStore(JdbcConnectionAccess access, JfoundryOutboxProperties properties) {
        return new JdbcOutboxMessageStore(access, properties.getTablePrefix());
    }
}
