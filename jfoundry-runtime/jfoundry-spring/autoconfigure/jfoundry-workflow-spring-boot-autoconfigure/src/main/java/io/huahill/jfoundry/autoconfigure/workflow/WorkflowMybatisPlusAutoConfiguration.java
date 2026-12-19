package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.infrastructure.workflow.mybatis.MybatisPlusWorkflowStore;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

@AutoConfiguration(afterName = "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration")
@ConditionalOnClass({MybatisPlusWorkflowStore.class, SqlSessionTemplate.class})
@ConditionalOnSingleCandidate(SqlSessionTemplate.class)
public class WorkflowMybatisPlusAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(WorkflowStore.class)
    WorkflowStore workflowMybatisPlusStore(SqlSessionTemplate session, Environment environment) {
        return new MybatisPlusWorkflowStore(session, environment.getProperty("jfoundry.workflow.table-prefix", "jfoundry_"));
    }
}
