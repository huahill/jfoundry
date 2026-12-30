package io.huahill.jfoundry.quarkus.integration;

import io.huahill.jfoundry.application.idempotency.CommandFingerprint;
import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.application.idempotency.IdempotencyInProgressException;
import io.huahill.jfoundry.application.idempotency.IdempotencyKey;
import io.huahill.jfoundry.application.idempotency.IdempotencyRequest;
import io.huahill.jfoundry.application.idempotency.IdempotencyScope;
import io.huahill.jfoundry.application.idempotency.IdempotencyStore;
import io.huahill.jfoundry.application.idempotency.ReconciliationOutcome;
import io.huahill.jfoundry.application.idempotency.RemoteExecutionOptions;
import io.huahill.jfoundry.application.idempotency.RemoteExecutionResult;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Status;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

@Path("/jfoundry/idempotency")
@ApplicationScoped
public class IdempotencyJpaResource {

    public record OrderSummary(String orderId, String state) {
    }

    private final IdempotencyExecutor idempotency;
    private final IdempotencyStore store;
    private final TransactionRunner transactions;
    private final EntityManager entityManager;
    private final DataSource dataSource;
    private final TransactionSynchronizationRegistry txRegistry;
    private volatile boolean schemaInitialized;

    public IdempotencyJpaResource(IdempotencyExecutor idempotency,
                                  IdempotencyStore store,
                                  TransactionRunner transactions,
                                  EntityManager entityManager,
                                  DataSource dataSource,
                                  TransactionSynchronizationRegistry txRegistry) {
        this.idempotency = idempotency;
        this.store = store;
        this.transactions = transactions;
        this.entityManager = entityManager;
        this.dataSource = dataSource;
        this.txRegistry = txRegistry;
    }

    @GET
    @Path("/local-commit-and-replay")
    @Produces(MediaType.TEXT_PLAIN)
    public String localCommitAndReplay() {
        ensureSchema();
        String key = "q-commit-" + UUID.randomUUID();
        String orderId = "ord-" + UUID.randomUUID();
        var request = IdempotencyRequest.of("quarkus.orders.create", key, CommandFingerprint.sha256(orderId));
        var invocations = new AtomicInteger();

        OrderSummary first = idempotency.executeLocal(request, OrderSummary.class, () -> {
            invocations.incrementAndGet();
            entityManager.persist(new QuarkusJpaOrderEntity(orderId, "CREATED"));
            return new OrderSummary(orderId, "CREATED");
        });
        OrderSummary replay = idempotency.executeLocal(request, OrderSummary.class, () -> {
            invocations.incrementAndGet();
            return new OrderSummary("dup", "DUP");
        });

        boolean persisted = transactions.call(() -> entityManager.find(QuarkusJpaOrderEntity.class, orderId) != null);
        return first.orderId().equals(replay.orderId()) + "," + invocations.get() + "," + persisted;
    }

    @GET
    @Path("/local-rollback")
    @Produces(MediaType.TEXT_PLAIN)
    public String localRollback() {
        ensureSchema();
        String key = "q-rollback-" + UUID.randomUUID();
        String orderId = "ord-rb-" + UUID.randomUUID();
        var request = IdempotencyRequest.of("quarkus.orders.create", key, CommandFingerprint.sha256(orderId));

        try {
            idempotency.executeLocal(request, OrderSummary.class, () -> {
                entityManager.persist(new QuarkusJpaOrderEntity(orderId, "PENDING"));
                entityManager.flush();
                throw new IllegalStateException("force rollback");
            });
        } catch (IllegalStateException ignored) {
            // Expected rollback.
        }

        boolean entityAbsent = transactions.call(() -> entityManager.find(QuarkusJpaOrderEntity.class, orderId) == null);
        boolean recordAbsent = transactions.call(() -> store.find(request.scope(), request.key()).isEmpty());
        return entityAbsent + "," + recordAbsent;
    }

    @GET
    @Path("/local-conflict")
    public String localConflict() {
        ensureSchema();
        String key = "q-conflict-" + UUID.randomUUID();
        var first = IdempotencyRequest.of("quarkus.orders.update", key, CommandFingerprint.sha256("a"));
        var conflicting = IdempotencyRequest.of("quarkus.orders.update", key, CommandFingerprint.sha256("b"));

        idempotency.executeLocal(first, OrderSummary.class, () -> new OrderSummary("1", "OK"));
        idempotency.executeLocal(conflicting, OrderSummary.class, () -> new OrderSummary("2", "NO"));
        return "unreachable";
    }

    @GET
    @Path("/in-progress")
    public String inProgress() {
        throw new IdempotencyInProgressException(
                IdempotencyScope.of("quarkus.remote.push"), IdempotencyKey.of("k-in-progress"),
                Instant.parse("2026-12-26T00:01:00Z"));
    }

    @GET
    @Path("/remote-unknown")
    public String remoteUnknown(@QueryParam("key") String key) {
        ensureSchema();
        String actualKey = (key == null || key.isBlank()) ? "q-remote-" + UUID.randomUUID() : key;
        var request = IdempotencyRequest.of("quarkus.remote.push", actualKey, CommandFingerprint.sha256(actualKey));
        idempotency.executeRemote(request, OrderSummary.class, () -> {
            if (txRegistry.getTransactionStatus() != Status.STATUS_NO_TRANSACTION) {
                throw new AssertionError("Remote action must run outside JTA transaction");
            }
            throw new IllegalStateException("remote gateway 504 timeout");
        });
        return "unreachable";
    }

    @GET
    @Path("/remote-reconcile")
    @Produces(MediaType.TEXT_PLAIN)
    public String remoteReconcile(@QueryParam("key") String key) {
        ensureSchema();
        var request = IdempotencyRequest.of("quarkus.remote.push", key, CommandFingerprint.sha256(key));
        OrderSummary settled = idempotency.executeRemote(
                request,
                OrderSummary.class,
                RemoteExecutionOptions.<OrderSummary>defaults()
                        .reconciler(record -> ReconciliationOutcome.confirmedCompleted(
                                new OrderSummary(key, "RECONCILED"))),
                () -> {
                    throw new AssertionError("Should not re-execute when reconciler confirms completion");
                });
        return settled.orderId() + ":" + settled.state();
    }

    private void ensureSchema() {
        if (schemaInitialized) {
            return;
        }
        synchronized (this) {
            if (schemaInitialized) {
                return;
            }
            try (var connection = dataSource.getConnection();
                 var statement = connection.createStatement();
                 var script = getClass().getResourceAsStream(
                         "/jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql")) {
                if (script == null) {
                    throw new IllegalStateException("Missing idempotency SQL template");
                }
                String ddl = new String(script.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "");
                for (String sql : ddl.split(";")) {
                    if (!sql.isBlank()) {
                        try {
                            statement.execute(sql);
                        } catch (SQLException ignored) {
                            // Table or index may already exist in PostgreSQL middleware profiles.
                        }
                    }
                }
                schemaInitialized = true;
            } catch (IOException | SQLException failure) {
                throw new IllegalStateException("Failed to initialize idempotency table", failure);
            }
        }
    }
}
