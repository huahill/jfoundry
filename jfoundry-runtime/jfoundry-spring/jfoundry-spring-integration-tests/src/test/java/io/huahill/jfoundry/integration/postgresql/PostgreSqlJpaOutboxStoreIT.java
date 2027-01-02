package io.huahill.jfoundry.integration.postgresql;

import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import io.huahill.jfoundry.integration.support.JpaOutboxInboxDatabaseConfig;
import io.huahill.jfoundry.integration.support.OutboxMessages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(classes = JpaOutboxInboxDatabaseConfig.class, properties = {
        "jfoundry.outbox.dispatcher.enabled=false",
        "spring.jpa.hibernate.ddl-auto=none"
})
class PostgreSqlJpaOutboxStoreIT {

    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("jfoundry")
            .withUsername("jfoundry")
            .withPassword("jfoundry");

    @Autowired
    private JdbcOutboxMessageStore store;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
        jdbcTemplate.update("delete from jfoundry_outbox_message");
    }

    @Test
    void claimDispatchableClaimsEachEventOnlyOnceUnderConcurrency() throws Exception {
        inTransaction(() -> {
            store.append(OutboxMessages.pending("evt-1"));
            store.append(OutboxMessages.pending("evt-2"));
            return null;
        });
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        List<String> claimedIds = java.util.Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> workers = new ArrayList<>();
        try {
            for (int i = 0; i < 4; i++) {
                int worker = i;
                workers.add(pool.submit(() -> {
                    await(start);
                    claimedIds.addAll(inTransaction(() -> store.claimDispatchable(1, "pod-" + worker))
                            .stream().map(OutboxMessage::getEventId).toList());
                }));
            }
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
            for (Future<?> worker : workers) {
                worker.get();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(claimedIds).containsExactlyInAnyOrder("evt-1", "evt-2");
        assertThat(claimedIds).doesNotHaveDuplicates();
    }

    @Test
    void currentClaimTokenGuardsPublication() {
        inTransaction(() -> {
            store.append(OutboxMessages.pending("evt-1"));
            return null;
        });
        OutboxMessage firstClaim = inTransaction(() -> store.claimDispatchable(1, "pod-a").getFirst());
        inTransaction(() -> store.recoverStuckDispatching(Instant.now().plusSeconds(1)));
        OutboxMessage secondClaim = inTransaction(() -> store.claimDispatchable(1, "pod-b").getFirst());

        inTransaction(() -> {
            store.markAsPublished("evt-1", firstClaim.getClaimToken());
            return null;
        });
        assertThat(value("select status from jfoundry_outbox_message where event_id = 'evt-1'"))
                .isEqualTo(OutboxMessageStatus.DISPATCHING.name());
        assertThat(value("select claim_token from jfoundry_outbox_message where event_id = 'evt-1'"))
                .isEqualTo(secondClaim.getClaimToken());

        inTransaction(() -> {
            store.markAsPublished("evt-1", secondClaim.getClaimToken());
            return null;
        });
        assertThat(value("select status from jfoundry_outbox_message where event_id = 'evt-1'"))
                .isEqualTo(OutboxMessageStatus.PUBLISHED.name());
    }

    @Test
    void recoveryReleasesStuckClaimsAndCleanupDeletesOnlyTerminalMessages() {
        inTransaction(() -> {
            store.append(OutboxMessages.pending("evt-1"));
            store.append(OutboxMessages.pending("evt-active"));
            return null;
        });
        inTransaction(() -> store.claimDispatchable(1, "pod-a"));

        assertThat(inTransaction(() -> store.recoverStuckDispatching(Instant.now().plusSeconds(1)))).isEqualTo(1);
        OutboxMessage recoveredClaim = inTransaction(() -> store.claimDispatchable(1, "pod-b").getFirst());
        inTransaction(() -> {
            store.markAsPublished("evt-1", recoveredClaim.getClaimToken());
            return null;
        });

        assertThat(inTransaction(() -> store.deleteByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.now().plusSeconds(1), 1))).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select count(*) from jfoundry_outbox_message", Integer.class)).isEqualTo(1);
        assertThat(value("select status from jfoundry_outbox_message where event_id = 'evt-active'"))
                .isEqualTo(OutboxMessageStatus.PENDING.name());
    }

    private <T> T inTransaction(Supplier<T> action) {
        return transactions.execute(ignored -> action.get());
    }

    private String value(String sql) {
        return jdbcTemplate.queryForObject(sql, String.class);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for concurrent workers", exception);
        }
    }
}
