package io.huahill.jfoundry.autoconfigure.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.context.annotation.Bean;
import io.huahill.jfoundry.infrastructure.persistence.mybatis.MybatisPlusConnectionAccess;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.SqlSessionUtils;

import java.sql.Connection;
import java.util.function.Function;

@AutoConfiguration(afterName = "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration")
@ConditionalOnClass({SqlSessionUtils.class, MybatisPlusConnectionAccess.class})
@ConditionalOnSingleCandidate(SqlSessionFactory.class)
public class MybatisPlusConnectionAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(JdbcConnectionAccess.class)
    JdbcConnectionAccess mybatisPlusConnectionAccess(SqlSessionFactory factory) {
        // Keep the session open for the entire callback, including reads outside a transaction.
        return new JdbcConnectionAccess() {
            @Override
            public <T> T connected(Function<Connection, T> action) {
                var session = SqlSessionUtils.getSqlSession(factory);
                try {
                    return new MybatisPlusConnectionAccess(session).connected(action);
                } finally {
                    SqlSessionUtils.closeSqlSession(session, factory);
                }
            }
        };
    }
}
