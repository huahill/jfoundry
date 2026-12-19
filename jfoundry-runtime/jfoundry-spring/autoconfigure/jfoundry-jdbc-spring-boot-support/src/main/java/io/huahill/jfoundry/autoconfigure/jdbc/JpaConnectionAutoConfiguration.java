package io.huahill.jfoundry.autoconfigure.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.annotation.Bean;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import jakarta.persistence.EntityManagerFactory;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

@AutoConfiguration(after = MybatisPlusConnectionAutoConfiguration.class,
        afterName = "org.springframework.boot.hibernate.autoconfigure.HibernateJpaAutoConfiguration")
@ConditionalOnClass({EntityManagerFactory.class, JpaConnectionAccess.class, SharedEntityManagerCreator.class})
@ConditionalOnSingleCandidate(EntityManagerFactory.class)
public class JpaConnectionAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(JdbcConnectionAccess.class)
    JdbcConnectionAccess jpaConnectionAccess(EntityManagerFactory factory) {
        return new JpaConnectionAccess(SharedEntityManagerCreator.createSharedEntityManager(factory));
    }
}
