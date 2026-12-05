package io.huahill.jfoundry.integration.nativeimage.jpa;

import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.infrastructure.outbox.jpa.JpaOutboxMessageStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@ActiveProfiles("native-jpa")
@SpringBootTest(classes = NativeJpaOutboxApplication.class,
        properties = "spring.autoconfigure.exclude="
                + "io.huahill.jfoundry.autoconfigure.inbox.InboxJpaEntityScanAutoConfiguration,"
                + "io.huahill.jfoundry.autoconfigure.outbox.persistence.OutboxMybatisPlusAutoConfiguration",
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NativeJpaOutboxApplicationTest {
    @Container
    static final PostgreSQLContainer postgresql = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private OutboxMessageStore outboxStore;

    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgresql::getJdbcUrl);
        properties.add("spring.datasource.username", postgresql::getUsername);
        properties.add("spring.datasource.password", postgresql::getPassword);
    }

    @Test
    void applicationServiceCommitsAndRollsBackWithItsJpaOutbox() throws Exception {
        assertThat(outboxStore).isInstanceOf(JpaOutboxMessageStore.class);
        NativeJpaOutboxAssertions.verify(port, postgresql.getJdbcUrl(),
                postgresql.getUsername(), postgresql.getPassword());
    }
}
