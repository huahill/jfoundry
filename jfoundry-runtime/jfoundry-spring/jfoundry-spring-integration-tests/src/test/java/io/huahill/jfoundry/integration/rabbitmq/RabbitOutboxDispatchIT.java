package io.huahill.jfoundry.integration.rabbitmq;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;
import io.huahill.jfoundry.application.messaging.SendResult;
import io.huahill.jfoundry.application.messaging.MessageSender;
import io.huahill.jfoundry.application.outbox.DefaultOutboxDispatchService;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import io.huahill.jfoundry.integration.support.OutboxInboxDatabaseConfig;
import io.huahill.jfoundry.integration.support.OutboxMessages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(
        classes = OutboxInboxDatabaseConfig.class,
        properties = "jfoundry.outbox.dispatcher.enabled=false"
)
class RabbitOutboxDispatchIT {

    private static final String EXCHANGE = "jfoundry.integration.outbox";
    private static final String ROUTING_KEY = "order.created";
    private static final String QUEUE = "jfoundry.integration.outbox.order.created";

    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.0")
            .withDatabaseName("jfoundry")
            .withUsername("jfoundry")
            .withPassword("jfoundry");

    @Container
    static final RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @Autowired
    private JdbcOutboxMessageStore store;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.datasource.driver-class-name", mysql::getDriverClassName);
        registry.add("spring.sql.init.mode", () -> "always");
        registry.add("spring.sql.init.schema-locations", () ->
                "classpath:jfoundry/sql/outbox/mysql/create_outbox_message.sql,"
                        + "classpath:jfoundry/sql/inbox/common/create_inbox_message.sql,"
                        + "classpath:jfoundry/sql/idempotency/mysql/create_idempotency_record.sql");
    }

    @BeforeEach
    void cleanDb() throws Exception {
        jdbc.update("DELETE FROM jfoundry_outbox_message");
        try (Connection connection = connectionFactory().newConnection();
             Channel channel = connection.createChannel()) {
            channel.exchangeDeclare(EXCHANGE, "direct", true, false, null);
            channel.queueDeclare(QUEUE, true, false, false, null);
            channel.queueBind(QUEUE, EXCHANGE, ROUTING_KEY);
            channel.queuePurge(QUEUE);
        }
    }

    @Test
    void dispatchPublishesRabbitMessageAndMarksOutboxPublished() throws Exception {
        store.append(OutboxMessages.pending(
                "evt-rabbit-1",
                EXCHANGE,
                ROUTING_KEY,
                "{\"event\":\"created\"}"));

        try (Connection connection = connectionFactory().newConnection();
             Channel channel = connection.createChannel()) {
            new DefaultOutboxDispatchService(
                    store,
                    rabbitSender(channel),
                    3,
                    retry -> Duration.ofMillis(10),
                    "it-pod").dispatch(10);
        }

        String payload = singleMessage();

        assertThat(payload).isEqualTo("{\"event\":\"created\"}");
        var data = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-rabbit-1");
        assertThat(data.get("status")).isEqualTo("PUBLISHED");
        assertThat(data.get("claim_token")).isNull();
        assertThat(data.get("claimed_at")).isNull();
        assertThat(data.get("claimed_by")).isNull();
    }

    @Test
    void dispatchFailureMarksOutboxFailedAndKeepsRetryMetadata() {
        store.append(OutboxMessages.pending(
                "evt-rabbit-fail",
                EXCHANGE,
                ROUTING_KEY,
                "{\"event\":\"created\"}"));

        new DefaultOutboxDispatchService(
                store,
                outbound -> SendResult.fail("broker down"),
                3,
                retry -> Duration.ofMillis(10),
                "it-pod").dispatch(10);

        var data = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-rabbit-fail");
        assertThat(data.get("status")).isEqualTo("FAILED");
        assertThat(data.get("retry_count")).isEqualTo(1);
        assertThat(((String) data.get("error_message"))).contains("broker down");
        assertThat(data.get("next_retry_at")).isNotNull();
        assertThat(data.get("claim_token")).isNull();
        assertThat(data.get("claimed_at")).isNull();
        assertThat(data.get("claimed_by")).isNull();
    }

    private static ConnectionFactory connectionFactory() {
        ConnectionFactory connectionFactory = new ConnectionFactory();
        connectionFactory.setHost(rabbitmq.getHost());
        connectionFactory.setPort(rabbitmq.getAmqpPort());
        connectionFactory.setUsername(rabbitmq.getAdminUsername());
        connectionFactory.setPassword(rabbitmq.getAdminPassword());
        return connectionFactory;
    }

    private static MessageSender rabbitSender(Channel channel) {
        return outbound -> {
            try {
                channel.basicPublish(outbound.topic(),
                        outbound.payloadKey() == null ? "" : outbound.payloadKey(),
                        null,
                        outbound.payload().getBytes(StandardCharsets.UTF_8));
                return SendResult.ok();
            } catch (Exception exception) {
                Throwable cause = exception.getCause() != null ? exception.getCause() : exception;
                return SendResult.fail(cause.getMessage());
            }
        };
    }

    private static String singleMessage() throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        try (Connection connection = connectionFactory().newConnection();
             Channel channel = connection.createChannel()) {
            while (System.nanoTime() < deadline) {
                GetResponse response = channel.basicGet(QUEUE, true);
                if (response != null) {
                    return new String(response.getBody(), StandardCharsets.UTF_8);
                }
                Thread.sleep(250);
            }
        }
        throw new AssertionError("No RabbitMQ message received from queue " + QUEUE);
    }
}
