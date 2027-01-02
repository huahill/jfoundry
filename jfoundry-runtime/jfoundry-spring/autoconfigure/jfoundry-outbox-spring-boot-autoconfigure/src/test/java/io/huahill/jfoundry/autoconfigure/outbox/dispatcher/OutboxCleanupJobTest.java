package io.huahill.jfoundry.autoconfigure.outbox.dispatcher;

import tools.jackson.databind.ObjectMapper;
import io.huahill.jfoundry.application.messaging.MessageSender;
import io.huahill.jfoundry.application.messaging.SendResult;
import io.huahill.jfoundry.application.outbox.DefaultOutboxMaintenance;
import io.huahill.jfoundry.application.outbox.OutboxDispatcher;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = OutboxCleanupJobTest.TestApp.class)
@TestPropertySource(properties = {
        "jfoundry.outbox.dispatcher.enabled=false",
        "jfoundry.outbox.dispatcher.interval=10m",
        "jfoundry.outbox.cleanup.published-retention-days=7",
        "jfoundry.outbox.cleanup.dead-lettered-retention-days=30",
        "jfoundry.outbox.cleanup.batch-size=100",
        "spring.datasource.url=jdbc:h2:mem:jfoundry-cleanup-test;DB_CLOSE_DELAY=-1",
        "spring.sql.init.schema-locations=classpath:outbox_message.sql,classpath:jfoundry/sql/inbox/common/create_inbox_message.sql"
})
class OutboxCleanupJobTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {
        /// DomainEventOutboxRecorderAutoConfiguration's payloadSerializer bean
        /// pulls in Jackson. Same pattern as OutboxTableNameOverrideTest /
        /// PaginationInterceptorDbTypeDefaultTest.
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        MessageSender messageSender() {
            return outbound -> SendResult.ok();
        }
    }

    @Autowired
    private OutboxMessageStore repository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Autowired
    private OutboxDispatcher outboxDispatcher;

    @BeforeEach
    void cleanDb() {
        jdbc.update("DELETE FROM jfoundry_outbox_message");
    }

    @Test
    void deletesOnlyOldTerminalRecords() {
        // Seed: 1 PUBLISHED 8 days ago (older than 7-day retention → deleted),
        //       1 PUBLISHED 1 day ago (within 7-day retention → kept).
        seed("evt-old", OutboxMessageStatus.PUBLISHED, Instant.now().minusSeconds(8 * 86400L));
        seed("evt-recent", OutboxMessageStatus.PUBLISHED, Instant.now().minusSeconds(86400L));

        int deleted = cleanup();

        assertThat(deleted).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-old")).isEmpty();
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-recent")).isNotEmpty();
    }

    @Test
    void deletesDeadLetteredOlderThanRetention() {
        // DEAD_LETTERED has a longer retention (30d) than PUBLISHED (7d).
        // Seed: 1 DEAD_LETTERED 40 days ago (> 30d → deleted),
        //       1 DEAD_LETTERED 10 days ago (< 30d → kept even though > PUBLISHED retention).
        seed("evt-dead-old", OutboxMessageStatus.DEAD_LETTERED, Instant.now().minusSeconds(40L * 86400L));
        seed("evt-dead-recent", OutboxMessageStatus.DEAD_LETTERED, Instant.now().minusSeconds(10L * 86400L));

        int deleted = cleanup();

        assertThat(deleted).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-dead-old")).isEmpty();
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-dead-recent")).isNotEmpty();
    }

    @Test
    void preservesNonTerminalRecords() {
        // PENDING / DISPATCHING / FAILED records must NEVER be deleted by the cleanup job,
        // regardless of age — only terminal states (PUBLISHED / DEAD_LETTERED) are eligible.
        seed("evt-pending", OutboxMessageStatus.PENDING, Instant.now().minusSeconds(365L * 86400L));
        seed("evt-failed", OutboxMessageStatus.FAILED, Instant.now().minusSeconds(365L * 86400L));

        int deleted = cleanup();

        assertThat(deleted).isZero();
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-pending")).isNotEmpty();
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-failed")).isNotEmpty();
    }

    @Test
    void batchSizeLoopsUntilAllDeleted() {
        // Seed more records than batch-size; repository must loop until all matching records are gone.
        // batch-size=100 (from @TestPropertySource); seed 250 PUBLISHED records 1 year ago.
        Instant yearAgo = Instant.now().minusSeconds(365L * 86400L);
        for (int i = 0; i < 250; i++) {
            seed("evt-batch-" + i, OutboxMessageStatus.PUBLISHED, yearAgo);
        }

        int deleted = cleanup();

        assertThat(deleted).isEqualTo(250);
        // Spot-check: first and last should be gone.
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-batch-0")).isEmpty();
        assertThat(jdbc.queryForList("SELECT event_id FROM jfoundry_outbox_message WHERE event_id = ?", "evt-batch-249")).isEmpty();
    }

    @Test
    void dispatchesThroughMybatisPlusStoreWithTheDefaultTransactionRunner() {
        seed("evt-dispatch", OutboxMessageStatus.PENDING, Instant.now());

        outboxDispatcher.dispatch(1);

        assertThat(jdbc.queryForObject("SELECT status FROM jfoundry_outbox_message WHERE event_id = ?", String.class, "evt-dispatch")).isEqualTo(OutboxMessageStatus.PUBLISHED.name());
    }

    private void seed(String id, OutboxMessageStatus status, Instant occurredAt) {
        OutboxMessage entry = OutboxMessage.newPending(
                id, "test.event", null, "test.type", "{}", occurredAt);
        repository.append(entry);
        jdbc.update("UPDATE jfoundry_outbox_message SET status = ? WHERE event_id = ?", status.name(), id);
        // Sanity: verify the seed actually landed in the expected terminal state.
        var seeded = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", id);
        assertThat(seeded).as("seeded entry must exist with status=%s", status).isNotNull();
        assertThat(seeded.get("status")).isEqualTo(status.name());
    }

    @Autowired
    private DefaultOutboxMaintenance outboxMaintenance;

    private int cleanup() {
        return outboxMaintenance.cleanUpTerminalMessages(7, 30, 100);
    }
}
