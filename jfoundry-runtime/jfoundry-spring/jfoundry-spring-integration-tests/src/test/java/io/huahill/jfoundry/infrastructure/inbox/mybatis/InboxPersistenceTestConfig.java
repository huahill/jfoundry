package io.huahill.jfoundry.infrastructure.inbox.mybatis;

import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import javax.sql.DataSource;

@SpringBootConfiguration
@EnableAutoConfiguration(excludeName = {
        "io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.idempotency.IdempotencyJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.workflow.WorkflowJdbcAutoConfiguration"
})
public class InboxPersistenceTestConfig {

    @Bean
    DataSource dataSource() {
        return new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .setName("jfoundry-inbox-test")
                .addScript("classpath:inbox_message.sql")
                .build();
    }

}
