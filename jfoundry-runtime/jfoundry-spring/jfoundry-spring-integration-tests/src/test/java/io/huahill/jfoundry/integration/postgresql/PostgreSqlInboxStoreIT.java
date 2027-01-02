package io.huahill.jfoundry.integration.postgresql;

import io.huahill.jfoundry.application.inbox.InboxClaim;
import io.huahill.jfoundry.application.inbox.InboxClaimResult;
import io.huahill.jfoundry.application.inbox.InboxClaimSource;
import io.huahill.jfoundry.application.inbox.InboxMessageStatus;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(classes = PostgreSqlOutboxInboxDatabaseConfig.class, properties = "jfoundry.outbox.dispatcher.enabled=false")
class PostgreSqlInboxStoreIT {

    private static final Duration LEASE = Duration.ofMinutes(5);

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("jfoundry").withUsername("jfoundry").withPassword("jfoundry");

    @Autowired private JdbcInboxMessageStore store;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;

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
    void cleanDb() { jdbc.update("DELETE FROM jfoundry_inbox_message"); }

    @Test
    void concurrentWorkersAcquireOnlyOneLease() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        AtomicInteger winners = new AtomicInteger();
        try {
            for (int i = 0; i < 4; i++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        if (claim("evt-1", "projection").result() == InboxClaimResult.CLAIMED) {
                            winners.incrementAndGet();
                        }
                    } catch (InterruptedException exception) {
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
        assertThat(winners.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM jfoundry_inbox_message", Integer.class)).isEqualTo(1);
    }

    @Test
    void terminalCompletionAndFailureRetryUseClaimTokens() {
        InboxClaim first = claim("evt-1", "projection");
        assertThat(store.markProcessed("evt-1", "projection", "stale", Instant.now())).isFalse();
        assertThat(store.markFailed("evt-1", "projection", first.claimToken(), "boom", Instant.now())).isTrue();

        InboxClaim retry = claim("evt-1", "projection");

        assertThat(retry.source()).isEqualTo(InboxClaimSource.FAILED_RETRY);
        assertThat(store.markProcessed("evt-1", "projection", retry.claimToken(), Instant.now())).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM jfoundry_inbox_message WHERE message_id = ? AND consumer_name = ?", String.class, "evt-1", "projection")).isEqualTo(InboxMessageStatus.PROCESSED.name());
        assertThat(claim("evt-1", "projection").result()).isEqualTo(InboxClaimResult.DUPLICATE);
    }

    @Test
    void expiredLeaseRejectsTheStaleOwner() {
        Instant firstAt = Instant.parse("2026-07-27T10:00:00Z");
        InboxClaim first = store.claim("evt-1", "projection", firstAt, LEASE);
        InboxClaim replacement = store.claim("evt-1", "projection", firstAt.plus(LEASE).plusSeconds(1), LEASE);

        assertThat(replacement.source()).isEqualTo(InboxClaimSource.EXPIRED_LEASE);
        assertThat(store.markProcessed("evt-1", "projection", first.claimToken(), Instant.now())).isFalse();
        assertThat(store.markProcessed("evt-1", "projection", replacement.claimToken(), Instant.now())).isTrue();
    }

    private InboxClaim claim(String messageId, String consumerName) {
        return store.claim(messageId, consumerName, Instant.now(), LEASE);
    }

}
