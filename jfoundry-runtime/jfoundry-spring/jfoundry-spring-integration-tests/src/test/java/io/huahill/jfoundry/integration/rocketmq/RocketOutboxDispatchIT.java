package io.huahill.jfoundry.integration.rocketmq;

import org.apache.rocketmq.client.consumer.DefaultLitePullConsumer;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.apache.rocketmq.common.message.MessageExt;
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
import org.testcontainers.containers.FixedHostPortGenericContainer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(
        classes = OutboxInboxDatabaseConfig.class,
        properties = "jfoundry.outbox.dispatcher.enabled=false"
)
class RocketOutboxDispatchIT {

    private static final String TOPIC = "jfoundry_integration_outbox";
    private static final DockerImageName ROCKETMQ_IMAGE = DockerImageName.parse("apache/rocketmq:5.5.0");
    private static final Network NETWORK = Network.newNetwork();

    @Container
    static final MySQLContainer mysql = new MySQLContainer("mysql:8.0")
            .withDatabaseName("jfoundry")
            .withUsername("jfoundry")
            .withPassword("jfoundry");

    @Container
    static final GenericContainer<?> nameserver = new GenericContainer<>(ROCKETMQ_IMAGE)
            .withNetwork(NETWORK)
            .withNetworkAliases("nameserver")
            .withExposedPorts(9876)
            .withCommand("sh", "mqnamesrv")
            .waitingFor(Wait.forLogMessage(".*The Name Server boot success.*", 1));

    @SuppressWarnings("resource")
    @Container
    static final FixedHostPortGenericContainer<?> broker = new FixedHostPortGenericContainer<>("apache/rocketmq:5.5.0")
            .withNetwork(NETWORK)
            .withFixedExposedPort(10911, 10911)
            .withExposedPorts(10909)
            .withCopyFileToContainer(MountableFile.forClasspathResource("rocketmq/broker.conf"),
                    "/home/rocketmq/rocketmq-5.5.0/conf/broker.conf")
            .withCommand("sh", "mqbroker", "-c", "/home/rocketmq/rocketmq-5.5.0/conf/broker.conf")
            .waitingFor(Wait.forLogMessage(".*boot success.*", 1))
            .dependsOn(nameserver);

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
    void cleanDb() {
        jdbc.update("DELETE FROM jfoundry_outbox_message");
    }

    @Test
    void dispatchPublishesRocketMessageAndMarksOutboxPublished() throws Exception {
        store.append(OutboxMessages.pending(
                "evt-rocket-1",
                TOPIC,
                "order-1",
                "{\"event\":\"created\"}"));
        DefaultMQProducer producer = producer();
        DefaultLitePullConsumer consumer = null;
        try {
            createTopicWhenBrokerRouteIsReady(producer);
            consumer = consumer();
            consumer.poll(1_000);

            new DefaultOutboxDispatchService(
                    store,
                    rocketSender(producer),
                    3,
                    retry -> Duration.ofMillis(10),
                    "it-pod").dispatch(10);

            MessageExt message = pollSingleMessage(consumer);

            assertThat(message.getTopic()).isEqualTo(TOPIC);
            assertThat(message.getKeys()).isEqualTo("order-1");
            assertThat(new String(message.getBody(), StandardCharsets.UTF_8)).isEqualTo("{\"event\":\"created\"}");
        } finally {
            if (consumer != null) {
                consumer.shutdown();
            }
            producer.shutdown();
        }

        var data = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-rocket-1");
        assertThat(data.get("status")).isEqualTo("PUBLISHED");
        assertThat(data.get("claim_token")).isNull();
        assertThat(data.get("claimed_at")).isNull();
        assertThat(data.get("claimed_by")).isNull();
    }

    @Test
    void dispatchFailureMarksOutboxFailedAndKeepsRetryMetadata() {
        store.append(OutboxMessages.pending(
                "evt-rocket-fail",
                TOPIC,
                "order-1",
                "{\"event\":\"created\"}"));

        new DefaultOutboxDispatchService(
                store,
                outbound -> SendResult.fail("broker down"),
                3,
                retry -> Duration.ofMillis(10),
                "it-pod").dispatch(10);

        var data = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-rocket-fail");
        assertThat(data.get("status")).isEqualTo("FAILED");
        assertThat(data.get("retry_count")).isEqualTo(1);
        assertThat(((String) data.get("error_message"))).contains("broker down");
        assertThat(data.get("next_retry_at")).isNotNull();
        assertThat(data.get("claim_token")).isNull();
        assertThat(data.get("claimed_at")).isNull();
        assertThat(data.get("claimed_by")).isNull();
    }

    private static DefaultMQProducer producer() throws Exception {
        DefaultMQProducer producer = new DefaultMQProducer("jfoundry-it-producer-" + UUID.randomUUID());
        producer.setNamesrvAddr(nameserverAddress());
        producer.setRetryTimesWhenSendFailed(0);
        producer.start();
        return producer;
    }

    private static MessageSender rocketSender(DefaultMQProducer producer) {
        return outbound -> {
            try {
                org.apache.rocketmq.common.message.Message message = new org.apache.rocketmq.common.message.Message(
                        outbound.topic(), outbound.payload().getBytes(StandardCharsets.UTF_8));
                if (outbound.payloadKey() != null) {
                    message.setKeys(outbound.payloadKey());
                }
                producer.send(message, 10_000L);
                return SendResult.ok();
            } catch (Exception exception) {
                Throwable cause = exception.getCause() != null ? exception.getCause() : exception;
                return SendResult.fail(cause.getMessage());
            }
        };
    }

    private static DefaultLitePullConsumer consumer() throws Exception {
        DefaultLitePullConsumer consumer = new DefaultLitePullConsumer("jfoundry-it-consumer-" + UUID.randomUUID());
        consumer.setNamesrvAddr(nameserverAddress());
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.subscribe(TOPIC, "*");
        consumer.start();
        return consumer;
    }

    private static MessageExt pollSingleMessage(DefaultLitePullConsumer consumer) {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            List<MessageExt> messages = consumer.poll(1_000);
            if (!messages.isEmpty()) {
                assertThat(messages).hasSize(1);
                return messages.get(0);
            }
        }
        throw new AssertionError("No RocketMQ message received from topic " + TOPIC);
    }

    private static void createTopicWhenBrokerRouteIsReady(DefaultMQProducer producer) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        Exception last = null;
        while (System.nanoTime() < deadline) {
            try {
                producer.createTopic("broker-a", TOPIC, 1, Map.of());
                if (!producer.fetchPublishMessageQueues(TOPIC).isEmpty()) {
                    return;
                }
            } catch (Exception e) {
                last = e;
            }
            Thread.sleep(500);
        }
        AssertionError error = new AssertionError("RocketMQ topic route was not ready for " + TOPIC);
        if (last != null) {
            error.initCause(last);
        }
        throw error;
    }

    private static String nameserverAddress() {
        return nameserver.getHost() + ":" + nameserver.getMappedPort(9876);
    }
}
