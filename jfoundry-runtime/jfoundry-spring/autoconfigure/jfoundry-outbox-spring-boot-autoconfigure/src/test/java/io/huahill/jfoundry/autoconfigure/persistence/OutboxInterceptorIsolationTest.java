package io.huahill.jfoundry.autoconfigure.persistence;

import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;


import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = OutboxInterceptorIsolationTest.TestApp.class)
@TestPropertySource(properties = {
        "jfoundry.outbox.dispatcher.enabled=false",
        "spring.autoconfigure.exclude=io.huahill.jfoundry.autoconfigure.outbox.dispatcher.OutboxDispatcherAutoConfiguration",
        "spring.datasource.url=jdbc:h2:mem:jfoundry-db-type-default;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:outbox_message.sql,classpath:jfoundry/sql/inbox/common/create_inbox_message.sql"
})
class OutboxInterceptorIsolationTest {

    @Autowired
    private org.springframework.context.ApplicationContext context;

    @Test
    void jdbcStoreDoesNotInstallMybatisInterceptors() {
        assertThat(context.getBeansOfType(MybatisPlusInterceptor.class)).isEmpty();
        assertThat(context.getBeansOfType(io.huahill.jfoundry.application.outbox.OutboxMessageStore.class)).hasSize(1);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
