package io.huahill.jfoundry.autoconfigure.inbox;

import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration(after = {MybatisPlusConnectionAutoConfiguration.class, JpaConnectionAutoConfiguration.class})
@ConditionalOnClass(JdbcInboxMessageStore.class)
@ConditionalOnBean(JdbcConnectionAccess.class)
@EnableConfigurationProperties(InboxProperties.class)
public class InboxJdbcAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(InboxMessageStore.class)
    public JdbcInboxMessageStore inboxStore(JdbcConnectionAccess access, InboxProperties properties) {
        return new JdbcInboxMessageStore(access, properties.getTablePrefix());
    }
}
