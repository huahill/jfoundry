package io.huahill.jfoundry.testing.jdbc;

import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStatus;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public final class OutboxStoreContract {
    private OutboxStoreContract() {}

    public static void verify(JdbcFixture db) throws Exception {
        var at = Instant.parse("2025-02-03T04:05:06Z");
        try (var c = db.open()) {
            c.setAutoCommit(false);
            var store = new JdbcOutboxMessageStore(db.access(c));
            for (var id : List.of("b", "a", "c")) {
                store.append(OutboxMessage.newPending(id, "topic", null, "Event", "{}", at));
            }
            c.commit();
            var page = store.claimDispatchable(2, "first");
            assertEquals(List.of("a", "b"), page.stream().map(OutboxMessage::getEventId).toList());
            c.rollback();
            var fresh = store.claimDispatchable(2, "second");
            assertNotEquals(page.getFirst().getClaimToken(), fresh.getFirst().getClaimToken());
            store.markAsPublished("a", page.getFirst().getClaimToken());
            assertEquals(OutboxMessageStatus.DISPATCHING, store.deliveries(List.of("a")).getFirst().status());
            for (var entry : fresh) store.markAsPublished(entry.getEventId(), entry.getClaimToken());
            assertEquals(2, store.deleteByStatusAndOccurredAtBefore(OutboxMessageStatus.PUBLISHED, at.plusSeconds(1), 1));
            assertEquals("c", store.claimDispatchable(1, "third").getFirst().getEventId());
            c.rollback();
        }
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var left = pool.submit(() -> claimOne(db, start, "left"));
            var right = pool.submit(() -> claimOne(db, start, "right"));
            assertEquals(Set.of("a", "b"), Set.of(left.get(10, TimeUnit.SECONDS), right.get(10, TimeUnit.SECONDS)));
        }
    }

    private static String claimOne(JdbcFixture db, CyclicBarrier start, String worker) throws Exception {
        try (var c = db.open()) {
            c.setAutoCommit(false);
            var store = new JdbcOutboxMessageStore(db.access(c));
            start.await(5, TimeUnit.SECONDS);
            var claimed = store.claimDispatchable(1, worker);
            c.commit();
            assertEquals(1, claimed.size());
            return claimed.getFirst().getEventId();
        }
    }
}
