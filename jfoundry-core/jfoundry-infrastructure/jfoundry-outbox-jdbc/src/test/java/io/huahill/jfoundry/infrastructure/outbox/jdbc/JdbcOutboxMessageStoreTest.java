package io.huahill.jfoundry.infrastructure.outbox.jdbc;

import io.huahill.jfoundry.application.outbox.*;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class JdbcOutboxMessageStoreTest {
    private Connection connection;
    private JdbcOutboxMessageStore store;

    @BeforeEach
    void open() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
        try (var script = getClass().getResourceAsStream("/jfoundry/sql/outbox/postgresql/create_outbox_message.sql");
             var statement = connection.createStatement()) {
            String ddl = new String(script.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "");
            for (String sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql);
        }
        connection.setAutoCommit(false);
        store = new JdbcOutboxMessageStore(JdbcConnectionAccess.borrowed(connection));
    }

    @AfterEach
    void close() throws Exception {
        connection.close();
    }

    private OutboxMessage message(String id, Instant at) {
        return OutboxMessage.newPending(id, "topic", null, "example.Event", "{}", at);
    }

    @Test
    void boundedOrderedClaimsAndRollback() throws Exception {
        for (String id : List.of("z", "b", "a")) store.append(message(id, Instant.EPOCH));
        store.append(message("early", Instant.EPOCH.minusSeconds(1)));
        connection.commit();
        var page = store.claimDispatchable(2, "node");
        assertEquals(List.of("early", "a"), page.stream().map(OutboxMessage::getEventId).toList());
        connection.rollback();
        var next = store.claimDispatchable(2, "node");
        assertNotEquals(next.getFirst().getClaimToken(), page.getFirst().getClaimToken());
        store.markAsPublished("early", page.getFirst().getClaimToken());
        assertEquals(OutboxMessageStatus.DISPATCHING, store.deliveries(List.of("early")).getFirst().status());
        store.markAsFailed("early", next.getFirst().getClaimToken(), null, 1, attempt -> Duration.ZERO);
        assertEquals(OutboxMessageStatus.DEAD_LETTERED, store.deliveries(List.of("early")).getFirst().status());
        store.reactivate("early");
        assertEquals(OutboxMessageStatus.PENDING, store.deliveries(List.of("early")).getFirst().status());
    }

    @Test
    void lostClaimAdvancesToTheNextCandidate() throws Exception {
        store.append(message("a", Instant.EPOCH));
        store.append(message("b", Instant.EPOCH));
        connection.commit();
        var contender = beforeFirstWrite(other -> {
            var winner = other.claimDispatchable(1, "first");
            assertEquals("a", winner.getFirst().getEventId());
        });
        assertEquals("b", contender.claimDispatchable(1, "second").getFirst().getEventId());
    }

    @Test
    void reactivationCannotOverwriteANewerClaim() throws Exception {
        var event = message("retry", Instant.EPOCH);
        event.setStatus(OutboxMessageStatus.DEAD_LETTERED);
        store.append(event);
        connection.commit();
        var contender = beforeFirstWrite(other -> {
            other.reactivate("retry");
            assertEquals(1, other.claimDispatchable(1, "first").size());
        });
        contender.reactivate("retry");
        assertEquals(OutboxMessageStatus.DISPATCHING, store.deliveries(List.of("retry")).getFirst().status());
    }

    @Test
    void cleanupRechecksStateAndContinuesAfterLosingAWholePage() throws Exception {
        for (String id : List.of("a", "b")) {
            var event = message(id, Instant.EPOCH);
            event.setStatus(OutboxMessageStatus.DEAD_LETTERED);
            store.append(event);
        }
        connection.commit();
        var contender = beforeFirstWrite(other -> other.reactivate("a"));
        assertEquals(1, contender.deleteByStatusAndOccurredAtBefore(
                OutboxMessageStatus.DEAD_LETTERED, Instant.now(), 1));
        assertEquals(OutboxMessageStatus.PENDING, store.deliveries(List.of("a", "b")).getFirst().status());
    }

    // Commit a competing transaction between selection and mutation without relying on thread timing.
    private JdbcOutboxMessageStore beforeFirstWrite(Consumer<JdbcOutboxMessageStore> compete) throws Exception {
        var url = connection.getMetaData().getURL();
        var once = new AtomicBoolean();
        var intercepted = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                    if (method.getName().equals("prepareStatement")
                            && !args[0].toString().stripLeading().startsWith("SELECT")
                            && once.compareAndSet(false, true)) {
                        try (var other = DriverManager.getConnection(url)) {
                            other.setAutoCommit(false);
                            compete.accept(new JdbcOutboxMessageStore(JdbcConnectionAccess.borrowed(other)));
                            other.commit();
                        }
                    }
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
        return new JdbcOutboxMessageStore(JdbcConnectionAccess.borrowed(intercepted));
    }

    @Test
    void cleanupRequiresTerminalStatusAndDoesNotCrossTheCutoff() {
        for (String id : List.of("a", "b", "c", "d")) {
            var event = message(id, id.equals("d") ? Instant.EPOCH.plusSeconds(1) : Instant.EPOCH);
            event.markPublished();
            store.append(event);
        }
        assertEquals(3, store.deleteByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.EPOCH.plusSeconds(1), 1));
        assertThrows(IllegalArgumentException.class, () -> store.deleteByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PENDING, Instant.now(), 10));
        assertThrows(IllegalArgumentException.class, () -> store.claimDispatchable(0, "worker"));
        assertThrows(IllegalArgumentException.class, () -> store.claimDispatchable(1, " "));
        assertThrows(IllegalArgumentException.class, () -> store.recoverStuckDispatching(null));
        assertThrows(IllegalArgumentException.class, () -> store.deleteByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.now(), 0));
    }

    @Test
    void claimsMultipleMessagesWithSingleBatchUpdateAndDeletesSingleBatch() throws Exception {
        for (int i = 0; i < 5; i++) {
            store.append(message("m-" + i, Instant.EPOCH.plusSeconds(i)));
        }
        connection.commit();

        var updates = new java.util.concurrent.atomic.AtomicInteger();
        var counted = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] {Connection.class}, (proxy, method, args) -> {
                    if ("prepareStatement".equals(method.getName())
                            && args[0].toString().stripLeading().startsWith("UPDATE")) {
                        updates.incrementAndGet();
                    }
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
        var countedStore = new JdbcOutboxMessageStore(JdbcConnectionAccess.borrowed(counted));
        var claimed = countedStore.claimDispatchable(5, "worker-batch");
        assertEquals(5, claimed.size());
        assertEquals(1, updates.get(), "Expected a single batch UPDATE for 5 claimed messages");

        for (var entry : claimed) {
            store.markAsPublished(entry.getEventId(), entry.getClaimToken());
        }
        connection.commit();

        assertEquals(2, store.deleteBatchByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.EPOCH.plusSeconds(10), 2));
        assertEquals(2, store.deleteBatchByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.EPOCH.plusSeconds(10), 2));
        assertEquals(1, store.deleteBatchByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.EPOCH.plusSeconds(10), 2));
        assertEquals(0, store.deleteBatchByStatusAndOccurredAtBefore(
                OutboxMessageStatus.PUBLISHED, Instant.EPOCH.plusSeconds(10), 2));
    }
}
