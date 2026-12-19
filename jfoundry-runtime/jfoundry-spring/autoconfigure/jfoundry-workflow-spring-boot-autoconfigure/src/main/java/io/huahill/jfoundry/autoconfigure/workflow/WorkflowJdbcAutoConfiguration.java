package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.autoconfigure.jdbc.JpaConnectionAutoConfiguration;
import io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

@AutoConfiguration(after = {MybatisPlusConnectionAutoConfiguration.class, JpaConnectionAutoConfiguration.class})
@ConditionalOnClass(JdbcWorkflowStore.class)
@ConditionalOnBean(JdbcConnectionAccess.class)
public class WorkflowJdbcAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(WorkflowStore.class)
    public JdbcWorkflowStore workflowStore(JdbcConnectionAccess access, Environment environment) {
        return new JdbcWorkflowStore(access,
                environment.getProperty("jfoundry.workflow.table-prefix", "jfoundry_"));
    }
}
