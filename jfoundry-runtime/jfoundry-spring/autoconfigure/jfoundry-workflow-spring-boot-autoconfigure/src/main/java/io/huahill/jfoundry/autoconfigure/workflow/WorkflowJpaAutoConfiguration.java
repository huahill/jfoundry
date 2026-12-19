package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.infrastructure.workflow.jpa.JpaWorkflowStore;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

@AutoConfiguration(afterName = {"org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.workflow.WorkflowMybatisPlusAutoConfiguration"})
@ConditionalOnClass({EntityManagerFactory.class, JpaWorkflowStore.class, SharedEntityManagerCreator.class})
@ConditionalOnSingleCandidate(EntityManagerFactory.class)
public class WorkflowJpaAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(WorkflowStore.class)
    WorkflowStore workflowJpaStore(EntityManagerFactory factory, Environment environment) {
        return new JpaWorkflowStore(SharedEntityManagerCreator.createSharedEntityManager(factory),
                environment.getProperty("jfoundry.workflow.table-prefix", "jfoundry_"));
    }
}
