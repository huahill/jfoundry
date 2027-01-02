package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.schema.SchemaProperties;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@AutoConfiguration(after = {MybatisPlusConnectionAutoConfiguration.class, JpaConnectionAutoConfiguration.class})
@ConditionalOnClass(JdbcWorkflowStore.class)
@ConditionalOnBean(JdbcConnectionAccess.class)
@EnableConfigurationProperties({WorkflowProperties.class, SchemaProperties.class})
public class WorkflowJdbcAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(WorkflowStore.class)
    public JdbcWorkflowStore workflowStore(JdbcConnectionAccess access, SchemaProperties schemaProperties) {
        return new JdbcWorkflowStore(access, schemaProperties.getTablePrefix());
    }
}
