package io.huahill.jfoundry.testing.jdbc;

import io.huahill.jfoundry.application.inbox.InboxClaim;
import io.huahill.jfoundry.application.inbox.InboxClaimSource;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

public final class InboxStoreContract {
    private InboxStoreContract() {}

    public static void verify(JdbcFixture db) throws Exception {
        var now = Instant.parse("2025-02-03T04:05:06Z");
        var lease = Duration.ofSeconds(10);
        try (var c = db.open(); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            c.setAutoCommit(false);
            var inbox = db.inbox(c);
            var first = inbox.claim("message", "consumer", now, lease);
            assertEquals(InboxClaimSource.FRESH, first.source());
            var ready = new CountDownLatch(1);
            var contender = pool.submit(() -> {
                try (var other = db.open()) {
                    other.setAutoCommit(false);
                    var competing = db.inbox(other);
                    ready.countDown();
                    var claim = competing.claim("message", "consumer", now, lease);
                    other.commit();
                    return claim;
                }
            });
            try {
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> contender.get(200, TimeUnit.MILLISECONDS));
            } finally {
                c.commit();
            }
            assertEquals(InboxClaim.inProgress(), contender.get(10, TimeUnit.SECONDS));
            assertEquals(InboxClaim.inProgress(), inbox.claim("message", "consumer", now.plus(lease), lease));
            var later = now.plusSeconds(11);
            var second = inbox.claim("message", "consumer", later, lease);
            assertEquals(InboxClaimSource.EXPIRED_LEASE, second.source());
            assertFalse(inbox.markProcessed("message", "consumer", first.claimToken(), later));
            assertTrue(inbox.markFailed("message", "consumer", second.claimToken(), "retry", later));
            var retry = inbox.claim("message", "consumer", later, lease);
            assertEquals(InboxClaimSource.FAILED_RETRY, retry.source());
            assertTrue(inbox.markProcessed("message", "consumer", retry.claimToken(), later));
            assertEquals(InboxClaim.duplicate(), inbox.claim("message", "consumer", later, lease));
            c.commit();
        }
    }
}
