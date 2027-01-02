package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.application.idempotency.IdempotencyStore;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.schema.SchemaProperties;
import io.huahill.jfoundry.infrastructure.idempotency.jdbc.JdbcIdempotencyStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/// Auto-configures {@link JdbcIdempotencyStore} on the active transaction-bound {@link JdbcConnectionAccess}.
@AutoConfiguration(after = {MybatisPlusConnectionAutoConfiguration.class, JpaConnectionAutoConfiguration.class})
@ConditionalOnClass(JdbcIdempotencyStore.class)
@ConditionalOnBean(JdbcConnectionAccess.class)
@EnableConfigurationProperties({IdempotencyProperties.class, SchemaProperties.class})
public class IdempotencyJdbcAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(IdempotencyStore.class)
    public JdbcIdempotencyStore idempotencyStore(JdbcConnectionAccess access, SchemaProperties schemaProperties) {
        return new JdbcIdempotencyStore(access, schemaProperties.getTablePrefix());
    }
}
