package io.huahill.jfoundry.infrastructure.outbox.mybatis;

import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import javax.sql.DataSource;

@SpringBootConfiguration
@EnableAutoConfiguration(excludeName = {
        "io.huahill.jfoundry.autoconfigure.inbox.InboxJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.idempotency.IdempotencyJdbcAutoConfiguration",
        "io.huahill.jfoundry.autoconfigure.workflow.WorkflowJdbcAutoConfiguration"
})
public class OutboxPersistenceTestConfig {

    @Bean
    DataSource dataSource() {
        return new EmbeddedDatabaseBuilder()
                .setType(EmbeddedDatabaseType.H2)
                .setName("jfoundry-outbox-test")
                .addScript("classpath:outbox_message.sql")
                .build();
    }

}
