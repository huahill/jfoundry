package io.huahill.jfoundry.infrastructure.outbox.mybatis;

import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// {@code recoverStuckDispatching} must reset DISPATCHING records whose
/// {@code claimed_at} is older than the cutoff back to PENDING, clearing
/// {@code claimed_at}/{@code claimed_by}. Fresh DISPATCHING records (claimedAt
/// within the threshold) must remain untouched.
@SpringBootTest(classes = RecoverStuckDispatchingTest.TestApp.class)
class RecoverStuckDispatchingTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration(excludeName = {
            "io.huahill.jfoundry.autoconfigure.inbox.InboxJdbcAutoConfiguration",
            "io.huahill.jfoundry.autoconfigure.idempotency.IdempotencyJdbcAutoConfiguration",
            "io.huahill.jfoundry.autoconfigure.workflow.WorkflowJdbcAutoConfiguration"
    })
    static class TestApp extends OutboxPersistenceTestConfig {
    }

    @Autowired
    private OutboxMessageStore repository;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @BeforeEach
    void cleanDb() {
        jdbc.update("DELETE FROM jfoundry_outbox_message");
    }

    @Test
    void stuckDispatchingRecordIsResetToPending() {
        // Seed a PENDING record and atomically claim it -> DISPATCHING.
        OutboxMessage entry = OutboxMessage.newPending(
                "evt-stuck", "test.event", null, "test.type", "{}", Instant.now());
        repository.append(entry);
        repository.claimDispatchable(1, "pod-stuck");

        // Manually age claimedAt to 10 minutes ago (simulating pod crash during DISPATCHING).
        jdbc.update("UPDATE jfoundry_outbox_message SET claimed_at = ? WHERE event_id = ?",
                java.sql.Timestamp.from(Instant.now().minus(Duration.ofMinutes(10))), "evt-stuck");

        // Recover with 5-minute cutoff: claimedAt=now-10m is strictly older than now-5m.
        int recovered = repository.recoverStuckDispatching(Instant.now().minus(Duration.ofMinutes(5)));

        assertThat(recovered).isEqualTo(1);

        // Verify record is back to PENDING and claim columns cleared.
        var reset = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-stuck");
        assertThat(reset.get("status")).isEqualTo(OutboxMessageStatus.PENDING.name());
        assertThat(reset.get("claimed_at")).isNull();
        assertThat(reset.get("claimed_by")).isNull();
    }

    @Test
    void freshDispatchingRecordIsNotReset() {
        // Seed + claim -> DISPATCHING with claimedAt = now (fresh).
        OutboxMessage entry = OutboxMessage.newPending(
                "evt-fresh", "test.event", null, "test.type", "{}", Instant.now());
        repository.append(entry);
        repository.claimDispatchable(1, "pod-fresh");

        // Recover with 5-minute cutoff: fresh record's claimedAt is NOT older than cutoff.
        int recovered = repository.recoverStuckDispatching(Instant.now().minus(Duration.ofMinutes(5)));

        assertThat(recovered).isZero();

        var untouched = jdbc.queryForMap("SELECT * FROM jfoundry_outbox_message WHERE event_id = ?", "evt-fresh");
        assertThat(untouched.get("status")).isEqualTo(OutboxMessageStatus.DISPATCHING.name());
        assertThat(untouched.get("claimed_by")).isEqualTo("pod-fresh");
    }

    @Test
    void recoverStuckDispatchingRejectsNullCutoff() {
        assertThatThrownBy(() -> repository.recoverStuckDispatching(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cutoff");
    }
}
