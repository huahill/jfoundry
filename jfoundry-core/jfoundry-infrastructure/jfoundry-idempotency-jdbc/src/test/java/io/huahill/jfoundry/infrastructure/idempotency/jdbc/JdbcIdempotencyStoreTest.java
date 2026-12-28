package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import io.huahill.jfoundry.application.idempotency.CommandFingerprint;
import io.huahill.jfoundry.application.idempotency.IdempotencyClaimMode;
import io.huahill.jfoundry.application.idempotency.IdempotencyClaimOutcome;
import io.huahill.jfoundry.application.idempotency.IdempotencyConflictException;
import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.application.idempotency.IdempotencyInProgressException;
import io.huahill.jfoundry.application.idempotency.IdempotencyKey;
import io.huahill.jfoundry.application.idempotency.IdempotencyOutcomeUnknownException;
import io.huahill.jfoundry.application.idempotency.IdempotencyRequest;
import io.huahill.jfoundry.application.idempotency.IdempotencyResultCodec;
import io.huahill.jfoundry.application.idempotency.IdempotencyScope;
import io.huahill.jfoundry.application.idempotency.IdempotencyStatus;
import io.huahill.jfoundry.application.idempotency.ReconciliationOutcome;
import io.huahill.jfoundry.application.idempotency.RemoteExecutionOptions;
import io.huahill.jfoundry.application.idempotency.RemoteExecutionResult;
import io.huahill.jfoundry.application.transaction.TransactionCallback;
import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionPropagation;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcIdempotencyStoreTest {

    private String jdbcUrl;
    private Connection keepAlive;
    private ThreadLocal<Connection> activeConnection;
    private JdbcConnectionAccess connectionAccess;
    private TransactionRunner transactions;
    private JdbcIdempotencyStore store;

    @BeforeEach
    void open() throws Exception {
        jdbcUrl = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        keepAlive = DriverManager.getConnection(jdbcUrl);
        try (var script = getClass().getResourceAsStream("/jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql");
             var statement = keepAlive.createStatement()) {
            assertThat(script).isNotNull();
            String ddl = new String(script.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "");
            for (String sql : ddl.split(";")) {
                if (!sql.isBlank()) {
                    statement.execute(sql);
                }
            }
            statement.execute("CREATE TABLE biz_environment (id VARCHAR(64) PRIMARY KEY, display_name VARCHAR(128) NOT NULL)");
        }
        activeConnection = new ThreadLocal<>();
        connectionAccess = new JdbcConnectionAccess() {
            @Override
            public <T> T connected(java.util.function.Function<Connection, T> action) {
                Connection existing = activeConnection.get();
                if (existing != null) {
                    return action.apply(existing);
                }
                try (Connection fresh = DriverManager.getConnection(jdbcUrl)) {
                    return action.apply(fresh);
                } catch (SQLException e) {
                    throw new IllegalStateException(e);
                }
            }
        };
        transactions = new JdbcTransactionRunner();
        store = new JdbcIdempotencyStore(connectionAccess);
    }

    @AfterEach
    void close() throws Exception {
        keepAlive.close();
    }

    @Test
    void modeASharesTransactionConnectionForJointCommitAndJointRollback() throws Exception {
        var executor = new IdempotencyExecutor(store, transactions);
        var commitReq = IdempotencyRequest.of("ci.env.create", "create-commit-1",
                CommandFingerprint.sha256("env-1", "alpha"));
        var calls = new AtomicInteger();

        String first = executor.executeLocal(commitReq, IdempotencyResultCodec.string(), () -> {
            calls.incrementAndGet();
            insertBusinessRow("env-1", "alpha");
            return "{\"envId\":\"env-1\"}";
        });
        assertThat(first).isEqualTo("{\"envId\":\"env-1\"}");
        assertThat(countBusinessRows("env-1")).isEqualTo(1);
        assertThat(store.find(commitReq.scope(), commitReq.key())).isPresent()
                .get()
                .extracting("status")
                .isEqualTo(IdempotencyStatus.COMPLETED);

        // Replay returns cached summary without writing another business row.
        String replay = executor.executeLocal(commitReq, IdempotencyResultCodec.string(), () -> {
            calls.incrementAndGet();
            insertBusinessRow("env-1-dup", "dup");
            return "{\"envId\":\"env-1-dup\"}";
        });
        assertThat(replay).isEqualTo("{\"envId\":\"env-1\"}");
        assertThat(calls.get()).isEqualTo(1);
        assertThat(countBusinessRows("env-1-dup")).isZero();

        // Joint rollback: business failure rolls back BOTH biz_environment and jfoundry_idempotency_record.
        var rollbackReq = IdempotencyRequest.of("ci.env.create", "create-rollback-1",
                CommandFingerprint.sha256("env-2", "beta"));
        assertThatThrownBy(() -> executor.executeLocal(rollbackReq, IdempotencyResultCodec.string(), () -> {
            insertBusinessRow("env-2", "beta");
            throw new IllegalStateException("simulated failure before commit");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(countBusinessRows("env-2")).isZero();
        assertThat(store.find(rollbackReq.scope(), rollbackReq.key())).isEmpty();

        // Retry with same key succeeds cleanly after joint rollback.
        String retried = executor.executeLocal(rollbackReq, IdempotencyResultCodec.string(), () -> {
            insertBusinessRow("env-2", "beta");
            return "{\"envId\":\"env-2\"}";
        });
        assertThat(retried).isEqualTo("{\"envId\":\"env-2\"}");
        assertThat(countBusinessRows("env-2")).isEqualTo(1);
    }

    @Test
    void modeARejectsDifferentFingerprintWithoutMutatingStoredRecord() {
        var executor = new IdempotencyExecutor(store, transactions);
        var original = IdempotencyRequest.of("ci.env.update", "key-conflict",
                CommandFingerprint.sha256("env-1", "name-1"));
        var modified = IdempotencyRequest.of("ci.env.update", "key-conflict",
                CommandFingerprint.sha256("env-1", "name-2"));

        assertThat(executor.executeLocal(original, IdempotencyResultCodec.string(), () -> "{\"ok\":true}"))
                .isEqualTo("{\"ok\":true}");

        assertThatThrownBy(() -> executor.executeLocal(modified, IdempotencyResultCodec.string(), () -> "{\"ok\":false}"))
                .isInstanceOf(IdempotencyConflictException.class);

        var record = store.find(original.scope(), original.key()).orElseThrow();
        assertThat(record.fingerprint()).isEqualTo(original.fingerprint());
        assertThat(record.resultPayload()).isEqualTo("{\"ok\":true}");
    }

    @Test
    void modeBPersistsInProgressOutsideRemoteCallAndHandlesLeaseExpiryAndReconciliation() {
        var now = new Instant[]{Instant.parse("2026-12-26T00:00:00Z")};
        Clock clock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now[0];
            }
        };
        var executor = new IdempotencyExecutor(store, transactions, null, clock,
                Duration.ofSeconds(30), Duration.ofHours(1));

        // 1. Concurrent re-entry during active lease fails with IdempotencyInProgressException.
        var req = IdempotencyRequest.of("ci.release.push", "remote-1", CommandFingerprint.sha256("rel-1"));
        String pushed = executor.executeRemote(req, IdempotencyResultCodec.string(), () -> {
            assertThat(activeConnection.get()).isNull(); // Strictly outside DB transaction!
            assertThatThrownBy(() -> executor.executeRemote(req, IdempotencyResultCodec.string(), () -> "dup"))
                    .isInstanceOf(IdempotencyInProgressException.class);
            return "{\"releaseId\":\"r-1\"}";
        });
        assertThat(pushed).isEqualTo("{\"releaseId\":\"r-1\"}");

        // 2. Expired IN_PROGRESS lease in Mode B escalates to OUTCOME_UNKNOWN, then reconciler confirms completion.
        var crashedReq = IdempotencyRequest.of("ci.release.push", "remote-crash", CommandFingerprint.sha256("rel-2"));
        var claim = transactions.call(() -> store.claim(
                crashedReq.scope(), crashedReq.key(), crashedReq.fingerprint(),
                now[0], Duration.ofSeconds(30), now[0].plus(Duration.ofHours(1)), IdempotencyClaimMode.REMOTE));
        assertThat(claim.outcome()).isEqualTo(IdempotencyClaimOutcome.ACQUIRED);

        now[0] = now[0].plusSeconds(31);
        assertThatThrownBy(() -> executor.executeRemote(crashedReq, IdempotencyResultCodec.string(), () -> "never"))
                .isInstanceOf(IdempotencyOutcomeUnknownException.class);
        assertThat(store.find(crashedReq.scope(), crashedReq.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.OUTCOME_UNKNOWN);

        // Stale claim token cannot settle the record anymore.
        boolean staleSettled = transactions.call(() -> store.markCompleted(
                crashedReq.scope(), crashedReq.key(), claim.claimToken(),
                "{\"stale\":true}", "String", now[0], now[0].plusSeconds(60)));
        assertThat(staleSettled).isFalse();

        // Reconciler confirms NOT executed -> allows fresh execution.
        String reconciled = executor.executeRemote(crashedReq, IdempotencyResultCodec.string(),
                RemoteExecutionOptions.<String>defaults()
                        .reconciler(record -> ReconciliationOutcome.confirmedNotExecuted("absent remotely")),
                () -> RemoteExecutionResult.completed("{\"releaseId\":\"r-2\"}"));
        assertThat(reconciled).isEqualTo("{\"releaseId\":\"r-2\"}");
        assertThat(store.find(crashedReq.scope(), crashedReq.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.COMPLETED);
    }

    @Test
    void purgeExpiredDeletesExpiredCompletedAndRetryableRowsInBatchesOnly() {
        Instant t0 = Instant.parse("2026-12-26T00:00:00Z");
        Instant exp = t0.plusSeconds(10);

        transactions.run(() -> {
            var c1 = store.claim(IdempotencyScope.of("s"), IdempotencyKey.of("k1"), CommandFingerprint.sha256("1"),
                    t0, Duration.ofSeconds(30), exp, IdempotencyClaimMode.LOCAL);
            store.markCompleted(IdempotencyScope.of("s"), IdempotencyKey.of("k1"), c1.claimToken(),
                    "{\"k\":1}", "S", t0, exp);

            var c2 = store.claim(IdempotencyScope.of("s"), IdempotencyKey.of("k2"), CommandFingerprint.sha256("2"),
                    t0, Duration.ofSeconds(30), exp, IdempotencyClaimMode.REMOTE);
            store.markFailedRetryable(IdempotencyScope.of("s"), IdempotencyKey.of("k2"), c2.claimToken(),
                    "E", "retry", t0);

            var c3 = store.claim(IdempotencyScope.of("s"), IdempotencyKey.of("k3"), CommandFingerprint.sha256("3"),
                    t0, Duration.ofSeconds(30), exp, IdempotencyClaimMode.REMOTE);
            store.markOutcomeUnknown(IdempotencyScope.of("s"), IdempotencyKey.of("k3"), c3.claimToken(),
                    "TIMEOUT", "unknown", t0);
        });

        assertThat(transactions.call(() -> store.purgeExpired(t0.plusSeconds(5), 10))).isZero();
        assertThat(transactions.call(() -> store.purgeExpired(t0.plusSeconds(11), 10))).isEqualTo(2);
        assertThat(transactions.call(() -> store.purgeExpired(t0.plusSeconds(11), 10))).isZero();
        // OUTCOME_UNKNOWN is never purged automatically.
        assertThat(store.find(IdempotencyScope.of("s"), IdempotencyKey.of("k3"))).isPresent();
    }

    @Test
    void supportsCustomTablePrefixAndRejectsInvalidPrefix() {
        var prefixed = new JdbcIdempotencyStore(connectionAccess, "ci_");
        assertThat(prefixed.tablePrefix()).isEqualTo("ci_");
        assertThat(prefixed.tableName()).isEqualTo("ci_idempotency_record");

        var unprefixed = new JdbcIdempotencyStore(connectionAccess, "");
        assertThat(unprefixed.tablePrefix()).isEmpty();
        assertThat(unprefixed.tableName()).isEqualTo("idempotency_record");

        assertThatThrownBy(() -> new JdbcIdempotencyStore(connectionAccess, "bad-table;drop"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JdbcIdempotencyStore(connectionAccess, "a".repeat(31)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void insertBusinessRow(String id, String displayName) {
        connectionAccess.execute(sql -> {
            sql.requireTransaction();
            return sql.write("INSERT INTO biz_environment (id, display_name) VALUES (?, ?)", id, displayName);
        });
    }

    private int countBusinessRows(String id) throws SQLException {
        try (var ps = keepAlive.prepareStatement("SELECT COUNT(*) FROM biz_environment WHERE id = ?")) {
            ps.setString(1, id);
            try (var rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private final class JdbcTransactionRunner implements TransactionRunner {
        @Override
        public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
            Connection previous = activeConnection.get();
            if (options.propagation() == TransactionPropagation.NOT_SUPPORTED) {
                activeConnection.remove();
                try {
                    return callback.execute();
                } finally {
                    if (previous != null) {
                        activeConnection.set(previous);
                    }
                }
            }
            if (options.propagation() == TransactionPropagation.REQUIRED && previous != null) {
                return callback.execute();
            }
            try (Connection txConn = DriverManager.getConnection(jdbcUrl)) {
                txConn.setAutoCommit(false);
                activeConnection.set(txConn);
                try {
                    T result = callback.execute();
                    txConn.commit();
                    return result;
                } catch (Throwable failure) {
                    try {
                        txConn.rollback();
                    } catch (SQLException rollbackFailure) {
                        failure.addSuppressed(rollbackFailure);
                    }
                    throw failure;
                } finally {
                    if (previous != null) {
                        activeConnection.set(previous);
                    } else {
                        activeConnection.remove();
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
