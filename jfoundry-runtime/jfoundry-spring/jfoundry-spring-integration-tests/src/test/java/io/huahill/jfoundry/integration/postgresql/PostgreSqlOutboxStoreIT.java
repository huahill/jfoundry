package io.huahill.jfoundry.integration.postgresql;

import io.huahill.jfoundry.application.outbox.BackoffStrategy;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import io.huahill.jfoundry.integration.support.OutboxMessages;
import io.huahill.jfoundry.integration.support.PostgreSqlOutboxInboxDatabaseConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(
        classes = PostgreSqlOutboxInboxDatabaseConfig.class,
        properties = "jfoundry.outbox.dispatcher.enabled=false"
)
class PostgreSqlOutboxStoreIT {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("jfoundry")
            .withUsername("jfoundry")
            .withPassword("jfoundry");

    @Autowired
    private JdbcOutboxMessageStore store;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private final BackoffStrategy fixedBackoff = attempts -> Duration.ofMillis(50);

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.datasource.driver-class-name", postgres::getDriverClassName);
        registry.add("spring.sql.init.mode", () -> "always");
        registry.add("spring.sql.init.schema-locations", () ->
                "classpath:jfoundry/sql/outbox/postgresql/create_outbox_message.sql,"
                        + "classpath:jfoundry/sql/inbox/common/create_inbox_message.sql,"
                        + "classpath:jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql");
    }

    @BeforeEach
    void cleanDb() {
        jdbc.update("DELETE FROM jfoundry_outbox_message");
    }

    @Test
    void claimDispatchableClaimsEachMessageOnceUnderConcurrency() throws Exception {
        store.append(OutboxMessages.pending("evt-1"));
        store.append(OutboxMessages.pending("evt-2"));

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<String> claimedIds = java.util.Collections.synchronizedList(new ArrayList<>());
        try {
            for (int i = 0; i < 4; i++) {
                int worker = i;
                pool.submit(() -> {
                    try {
                        start.await();
                        store.claimDispatchable(1, "pod-" + worker)
                                .forEach(message -> claimedIds.add(message.getEventId()));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }

            start.countDown();
            pool.shutdown();

            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(claimedIds).containsExactlyInAnyOrder("evt-1", "evt-2");
        assertThat(claimedIds).doesNotHaveDuplicates();
        assertThat(jdbc.queryForObject("SELECT status FROM jfoundry_outbox_message WHERE event_id = ?", String.class, "evt-1")).isEqualTo("DISPATCHING");
        assertThat(jdbc.queryForObject("SELECT status FROM jfoundry_outbox_message WHERE event_id = ?", String.class, "evt-2")).isEqualTo("DISPATCHING");
    }

    @Test
    void markAsPublishedRequiresCurrentClaimToken() {
        store.append(OutboxMessages.pending("evt-1"));
        OutboxMessage firstClaim = store.claimDispatchable(1, "pod-a").get(0);
        store.recoverStuckDispatching(Instant.now().plusSeconds(1));
        OutboxMessage secondClaim = store.claimDispatchable(1, "pod-b").get(0);

        store.markAsPublished("evt-1", firstClaim.getClaimToken());

        var data = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-1");
        assertThat(data.get("status")).isEqualTo("DISPATCHING");
        assertThat(data.get("claim_token")).isEqualTo(secondClaim.getClaimToken());

        store.markAsPublished("evt-1", secondClaim.getClaimToken());

        var published = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-1");
        assertThat(published.get("status")).isEqualTo("PUBLISHED");
        assertThat(published.get("claim_token")).isNull();
        assertThat(published.get("claimed_at")).isNull();
        assertThat(published.get("claimed_by")).isNull();
    }

    @Test
    void markAsFailedRequiresCurrentClaimToken() {
        store.append(OutboxMessages.pending("evt-1"));
        OutboxMessage firstClaim = store.claimDispatchable(1, "pod-a").get(0);
        store.recoverStuckDispatching(Instant.now().plusSeconds(1));
        OutboxMessage secondClaim = store.claimDispatchable(1, "pod-b").get(0);

        store.markAsFailed("evt-1", firstClaim.getClaimToken(), "boom", 5, fixedBackoff);

        var data = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-1");
        assertThat(data.get("status")).isEqualTo("DISPATCHING");
        assertThat(data.get("claim_token")).isEqualTo(secondClaim.getClaimToken());
        assertThat(((String) data.get("error_message"))).isNull();

        store.markAsFailed("evt-1", secondClaim.getClaimToken(), "broker down", 5, fixedBackoff);

        var failed = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-1");
        assertThat(failed.get("status")).isEqualTo("FAILED");
        assertThat(failed.get("retry_count")).isEqualTo(1);
        assertThat(((String) failed.get("error_message"))).isEqualTo("broker down");
        assertThat(failed.get("next_retry_at")).isNotNull();
        assertThat(failed.get("claim_token")).isNull();
        assertThat(failed.get("claimed_at")).isNull();
        assertThat(failed.get("claimed_by")).isNull();
    }

    @Test
    void recoverStuckDispatchingReleasesExpiredClaims() {
        store.append(OutboxMessages.pending("evt-1"));
        store.claimDispatchable(1, "pod-a");
        jdbc.update("UPDATE jfoundry_outbox_message SET claimed_at = ? WHERE event_id = ?",
                java.sql.Timestamp.from(Instant.now().minus(Duration.ofMinutes(10))), "evt-1");

        int recovered = store.recoverStuckDispatching(Instant.now().minus(Duration.ofMinutes(5)));

        assertThat(recovered).isEqualTo(1);
        var data = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-1");
        assertThat(data.get("status")).isEqualTo("PENDING");
        assertThat(data.get("claim_token")).isNull();
        assertThat(data.get("claimed_at")).isNull();
        assertThat(data.get("claimed_by")).isNull();
        assertThat(store.claimDispatchable(1, "pod-b")).hasSize(1);
    }

    @Test
    void deleteByStatusAndOccurredAtBeforeKeepsRecentAndActiveMessages() {
        Instant old = Instant.now().minus(Duration.ofDays(10));
        Instant recent = Instant.now();
        store.append(OutboxMessages.pending("published-old", "topic", null, "{}"));
        store.append(OutboxMessages.pending("published-recent", "topic", null, "{}"));
        store.append(OutboxMessages.pending("pending-old", "topic", null, "{}"));
        jdbc.update("UPDATE jfoundry_outbox_message SET occurred_at = ?, status = ? WHERE event_id = ?",
                java.sql.Timestamp.from(old), "PUBLISHED", "published-old");
        jdbc.update("UPDATE jfoundry_outbox_message SET occurred_at = ?, status = ? WHERE event_id = ?",
                java.sql.Timestamp.from(recent), "PUBLISHED", "published-recent");
        jdbc.update("UPDATE jfoundry_outbox_message SET occurred_at = ?, status = ? WHERE event_id = ?",
                java.sql.Timestamp.from(old), "PENDING", "pending-old");

        int deleted = store.deleteByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.now().minus(Duration.ofDays(1)), 1);

        assertThat(deleted).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "published-old")).isEmpty();
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "published-recent")).isNotEmpty();
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "pending-old")).isNotEmpty();
    }

    @Test
    void largePayloadRoundTripsThroughPostgreSql() {
        String payload = OutboxMessages.payloadOfSize(1024 * 1024 + 128);

        store.append(OutboxMessages.pending("evt-large", "topic", "key", payload));

        OutboxMessage loaded = store.claimDispatchable(1, "test").get(0);
        assertThat(loaded.getPayloadJson()).isEqualTo(payload);
    }
}
