package io.huahill.jfoundry.application.idempotency;

import io.huahill.jfoundry.application.exception.InvalidArgumentException;
import io.huahill.jfoundry.application.transaction.TransactionCallback;
import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionPropagation;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyExecutorTest {

    private static final IdempotencyResultCodec<String> SUMMARY_CODEC = new IdempotencyResultCodec<>() {
        @Override
        public String encode(String value) {
            return "{\"summary\":\"" + value + "\"}";
        }

        @Override
        public String decode(String payload) {
            return payload.substring("{\"summary\":\"".length(), payload.length() - 2);
        }

        @Override
        public String resultType() {
            return "Summary";
        }
    };

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant start) {
            this.current = start;
        }

        void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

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
            return current;
        }
    }

    private static final class RecordingTransactionRunner implements TransactionRunner {
        final List<TransactionPropagation> propagations = new ArrayList<>();
        boolean inTransaction;

        @Override
        public <T> T call(TransactionOptions options, TransactionCallback<T> callback) {
            propagations.add(options.propagation());
            boolean previous = inTransaction;
            inTransaction = options.propagation() != TransactionPropagation.NOT_SUPPORTED;
            try {
                return callback.execute();
            } finally {
                inTransaction = previous;
            }
        }
    }

    @Test
    void modeAExecutesOnceAndReplaysLightWeightSummaryOnDuplicateKey() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var clock = new MutableClock(Instant.parse("2026-12-26T00:00:00Z"));
        var executor = new IdempotencyExecutor(store, tx, null, clock, Duration.ofSeconds(30), Duration.ofHours(1));

        var request = IdempotencyRequest.of("ci.env.update", "intent-1",
                CommandFingerprint.sha256("env-1", "name-A"));
        var invocations = new AtomicInteger();

        String first = executor.executeLocal(request, SUMMARY_CODEC, () -> {
            assertThat(tx.inTransaction).isTrue();
            invocations.incrementAndGet();
            return "env-1:v1";
        });
        String second = executor.executeLocal(request, SUMMARY_CODEC, () -> {
            invocations.incrementAndGet();
            return "env-1:v2";
        });

        assertThat(first).isEqualTo("env-1:v1");
        assertThat(second).isEqualTo("env-1:v1");
        assertThat(invocations.get()).isEqualTo(1);
        var stored = store.find(request.scope(), request.key()).orElseThrow();
        assertThat(stored.status()).isEqualTo(IdempotencyStatus.COMPLETED);
        assertThat(stored.resultPayload()).isEqualTo("{\"summary\":\"env-1:v1\"}");
        assertThat(stored.resultType()).isEqualTo("Summary");
    }

    @Test
    void modeARejectsSameKeyWithDifferentFingerprint() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var executor = new IdempotencyExecutor(store, tx);

        var first = IdempotencyRequest.of("ci.env.update", "intent-2",
                CommandFingerprint.sha256("env-1", "name-A"));
        var conflicting = IdempotencyRequest.of("ci.env.update", "intent-2",
                CommandFingerprint.sha256("env-1", "name-B"));

        executor.executeLocal(first, IdempotencyResultCodec.string(), () -> "ok");

        assertThatThrownBy(() -> executor.executeLocal(conflicting, IdempotencyResultCodec.string(), () -> "bad"))
                .isInstanceOf(IdempotencyConflictException.class)
                .satisfies(ex -> {
                    var conflict = (IdempotencyConflictException) ex;
                    assertThat(conflict.problemCode()).contains(IdempotencyConflictException.PROBLEM_CODE);
                    assertThat(conflict.scope()).isEqualTo(conflicting.scope());
                    assertThat(conflict.key()).isEqualTo(conflicting.key());
                });
    }

    @Test
    void modeASupportsVoidCommandsAndConfiguredSerializer() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        IdempotencyPayloadSerializer serializer = new IdempotencyPayloadSerializer() {
            @Override
            public String serialize(Object value) {
                return "JSON:" + value;
            }

            @Override
            public <T> T deserialize(String payload, Class<T> targetType) {
                return targetType.cast(payload.substring("JSON:".length()));
            }
        };
        var executor = new IdempotencyExecutor(store, tx, serializer);

        var voidReq = IdempotencyRequest.of("ci.env.unbind", "unbind-1", CommandFingerprint.sha256("env-9"));
        var voidCalls = new AtomicInteger();
        executor.executeLocalVoid(voidReq, voidCalls::incrementAndGet);
        executor.executeLocalVoid(voidReq, voidCalls::incrementAndGet);
        assertThat(voidCalls.get()).isEqualTo(1);
        assertThat(store.find(voidReq.scope(), voidReq.key()).orElseThrow().resultPayload()).isNull();

        var typedReq = IdempotencyRequest.of("ci.env.bind", "bind-1", CommandFingerprint.sha256("env-10"));
        assertThat(executor.executeLocal(typedReq, String.class, () -> "bound-10")).isEqualTo("bound-10");
        assertThat(executor.executeLocal(typedReq, String.class, () -> "never")).isEqualTo("bound-10");
    }

    @Test
    void modeBRunsRemoteCallOutsideTransactionsAndSettlesInSecondTransaction() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var clock = new MutableClock(Instant.parse("2026-12-26T00:00:00Z"));
        var executor = new IdempotencyExecutor(store, tx, null, clock, Duration.ofSeconds(30), Duration.ofHours(1));

        var request = IdempotencyRequest.of("ci.release.push", "push-1", CommandFingerprint.sha256("rel-1"));
        var remoteCalls = new AtomicInteger();

        String result = executor.executeRemote(request, SUMMARY_CODEC, () -> {
            assertThat(tx.inTransaction).isFalse();
            var inFlight = store.find(request.scope(), request.key()).orElseThrow();
            assertThat(inFlight.status()).isEqualTo(IdempotencyStatus.IN_PROGRESS);
            assertThat(inFlight.claimToken()).isNotBlank();
            remoteCalls.incrementAndGet();
            return "release-100";
        });

        assertThat(result).isEqualTo("release-100");
        assertThat(remoteCalls.get()).isEqualTo(1);
        assertThat(tx.propagations).containsExactly(
                TransactionPropagation.REQUIRES_NEW,
                TransactionPropagation.NOT_SUPPORTED,
                TransactionPropagation.REQUIRES_NEW);

        // Replay hits COMPLETED in TX 1 without invoking remote action again.
        String replayed = executor.executeRemote(request, SUMMARY_CODEC, () -> {
            remoteCalls.incrementAndGet();
            return "release-999";
        });
        assertThat(replayed).isEqualTo("release-100");
        assertThat(remoteCalls.get()).isEqualTo(1);
    }

    @Test
    void modeBRejectsConcurrentReentryWhileLeaseIsActive() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var clock = new MutableClock(Instant.parse("2026-12-26T00:00:00Z"));
        var executor = new IdempotencyExecutor(store, tx, null, clock, Duration.ofSeconds(30), Duration.ofHours(1));

        var request = IdempotencyRequest.of("ci.release.push", "push-concurrent", CommandFingerprint.sha256("rel-2"));

        String first = executor.executeRemote(request, SUMMARY_CODEC, () -> {
            assertThatThrownBy(() -> executor.executeRemote(request, SUMMARY_CODEC, () -> "duplicate"))
                    .isInstanceOf(IdempotencyInProgressException.class)
                    .satisfies(ex -> {
                        var inProgress = (IdempotencyInProgressException) ex;
                        assertThat(inProgress.problemCode()).contains(IdempotencyInProgressException.PROBLEM_CODE);
                        assertThat(inProgress.leaseExpiresAt()).isEqualTo(Instant.parse("2026-12-26T00:00:30Z"));
                    });
            return "winner";
        });

        assertThat(first).isEqualTo("winner");
    }

    @Test
    void modeBAllowsRetryAfterClassifiedRetryableFailure() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var executor = new IdempotencyExecutor(store, tx);

        var request = IdempotencyRequest.of("ci.release.push", "push-retryable", CommandFingerprint.sha256("rel-3"));
        var attempts = new AtomicInteger();
        var options = RemoteExecutionOptions.<String>defaults()
                .retryableIf(InvalidArgumentException.class::isInstance);

        assertThatThrownBy(() -> executor.executeRemote(request, SUMMARY_CODEC, options, () -> {
            attempts.incrementAndGet();
            throw new InvalidArgumentException("pre-flight check rejected");
        })).isInstanceOf(InvalidArgumentException.class);

        assertThat(store.find(request.scope(), request.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.FAILED_RETRYABLE);

        String succeeded = executor.executeRemote(request, SUMMARY_CODEC, options, () -> {
            attempts.incrementAndGet();
            return RemoteExecutionResult.completed("rel-3-ok");
        });
        assertThat(succeeded).isEqualTo("rel-3-ok");
        assertThat(attempts.get()).isEqualTo(2);
    }

    @Test
    void modeBMarksAmbiguousFailureAsOutcomeUnknownAndRefusesBlindReplay() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var executor = new IdempotencyExecutor(store, tx);

        var request = IdempotencyRequest.of("ci.release.push", "push-timeout", CommandFingerprint.sha256("rel-4"));
        var calls = new AtomicInteger();

        assertThatThrownBy(() -> executor.executeRemote(request, SUMMARY_CODEC, () -> {
            calls.incrementAndGet();
            throw new IllegalStateException("Read timed out after 10000ms");
        }))
                .isInstanceOf(IdempotencyOutcomeUnknownException.class)
                .hasCauseInstanceOf(IllegalStateException.class);

        assertThat(store.find(request.scope(), request.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.OUTCOME_UNKNOWN);

        // Second call without reconciler MUST refuse blind replay.
        assertThatThrownBy(() -> executor.executeRemote(request, SUMMARY_CODEC, () -> {
            calls.incrementAndGet();
            return "should-never-run";
        }))
                .isInstanceOf(IdempotencyOutcomeUnknownException.class)
                .satisfies(ex -> assertThat(((IdempotencyOutcomeUnknownException) ex).problemCode())
                        .contains(IdempotencyOutcomeUnknownException.PROBLEM_CODE));
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void modeBEscalatesExpiredLeaseToOutcomeUnknownAndSupportsReconcilerOutcomes() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var clock = new MutableClock(Instant.parse("2026-12-26T00:00:00Z"));
        var executor = new IdempotencyExecutor(store, tx, null, clock, Duration.ofSeconds(30), Duration.ofHours(1));

        // Simulate a crashed process that left an IN_PROGRESS row behind in TX 1.
        var reqCompleted = IdempotencyRequest.of("ci.release.push", "crash-1", CommandFingerprint.sha256("rel-5"));
        store.claim(reqCompleted.scope(), reqCompleted.key(), reqCompleted.fingerprint(),
                clock.instant(), Duration.ofSeconds(30), clock.instant().plus(Duration.ofHours(1)),
                IdempotencyClaimMode.REMOTE);

        clock.advance(Duration.ofSeconds(31));

        // Without reconciler: escalates expired lease to OUTCOME_UNKNOWN and blocks blind replay.
        assertThatThrownBy(() -> executor.executeRemote(reqCompleted, SUMMARY_CODEC, () -> "never"))
                .isInstanceOf(IdempotencyOutcomeUnknownException.class);
        assertThat(store.find(reqCompleted.scope(), reqCompleted.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.OUTCOME_UNKNOWN);

        // With reconciler confirming remote completion: settles to COMPLETED and returns result.
        var verified = executor.executeRemote(reqCompleted, SUMMARY_CODEC,
                RemoteExecutionOptions.<String>defaults().reconciler(record -> {
                    assertThat(tx.inTransaction).isFalse();
                    return ReconciliationOutcome.confirmedCompleted("reconciled-5");
                }),
                () -> RemoteExecutionResult.completed("never"));
        assertThat(verified).isEqualTo("reconciled-5");
        assertThat(store.find(reqCompleted.scope(), reqCompleted.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.COMPLETED);

        // With reconciler confirming NOT executed: transitions back to IN_PROGRESS and runs remote action.
        var reqNotExecuted = IdempotencyRequest.of("ci.release.push", "crash-2", CommandFingerprint.sha256("rel-6"));
        var claim = store.claim(reqNotExecuted.scope(), reqNotExecuted.key(), reqNotExecuted.fingerprint(),
                clock.instant(), Duration.ofSeconds(30), clock.instant().plus(Duration.ofHours(1)),
                IdempotencyClaimMode.REMOTE);
        store.markOutcomeUnknown(reqNotExecuted.scope(), reqNotExecuted.key(), claim.claimToken(),
                "HTTP_504", "Gateway timeout", clock.instant());

        var executed = new AtomicInteger();
        var retried = executor.executeRemote(reqNotExecuted, SUMMARY_CODEC,
                RemoteExecutionOptions.<String>defaults()
                        .reconciler(record -> ReconciliationOutcome.confirmedNotExecuted("remote order absent")),
                () -> {
                    executed.incrementAndGet();
                    return RemoteExecutionResult.completed("fresh-6");
                });
        assertThat(retried).isEqualTo("fresh-6");
        assertThat(executed.get()).isEqualTo(1);
        assertThat(store.find(reqNotExecuted.scope(), reqNotExecuted.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.COMPLETED);

        // With reconciler returning StillUnknown: stays OUTCOME_UNKNOWN and throws.
        var reqStillUnknown = IdempotencyRequest.of("ci.release.push", "crash-3", CommandFingerprint.sha256("rel-7"));
        var claim3 = store.claim(reqStillUnknown.scope(), reqStillUnknown.key(), reqStillUnknown.fingerprint(),
                clock.instant(), Duration.ofSeconds(30), clock.instant().plus(Duration.ofHours(1)),
                IdempotencyClaimMode.REMOTE);
        store.markOutcomeUnknown(reqStillUnknown.scope(), reqStillUnknown.key(), claim3.claimToken(),
                "TIMEOUT", "initial timeout", clock.instant());

        assertThatThrownBy(() -> executor.executeRemote(reqStillUnknown, SUMMARY_CODEC,
                RemoteExecutionOptions.<String>defaults()
                        .reconciler(record -> ReconciliationOutcome.stillUnknown("REMOTE_UNREACHABLE", "still down")),
                () -> RemoteExecutionResult.completed("never")))
                .isInstanceOf(IdempotencyOutcomeUnknownException.class)
                .satisfies(ex -> assertThat(((IdempotencyOutcomeUnknownException) ex).errorCode())
                        .isEqualTo("REMOTE_UNREACHABLE"));
    }

    @Test
    void modeBRethrowsErrorImmediatelyAfterMarkingOutcomeUnknown() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var executor = new IdempotencyExecutor(store, tx);
        var request = IdempotencyRequest.of("ci.release.push", "err-1", CommandFingerprint.sha256("rel-err"));

        assertThatThrownBy(() -> executor.executeRemote(request, SUMMARY_CODEC, () -> {
            throw new AssertionError("fatal error");
        })).isInstanceOf(AssertionError.class).hasMessage("fatal error");

        assertThat(store.find(request.scope(), request.key()).orElseThrow().status())
                .isEqualTo(IdempotencyStatus.OUTCOME_UNKNOWN);
    }

    @Test
    void purgeExpiredRemovesOnlyExpiredCompletedAndRetryableRecords() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var clock = new MutableClock(Instant.parse("2026-12-26T00:00:00Z"));
        var executor = new IdempotencyExecutor(store, tx, null, clock, Duration.ofSeconds(30), Duration.ofMinutes(10));

        var completedReq = IdempotencyRequest.of("s", "k-completed", CommandFingerprint.sha256("1"));
        executor.executeLocal(completedReq, SUMMARY_CODEC, () -> "done");

        var unknownReq = IdempotencyRequest.of("s", "k-unknown", CommandFingerprint.sha256("2"));
        assertThatThrownBy(() -> executor.executeRemote(unknownReq, SUMMARY_CODEC, () -> {
            throw new RuntimeException("timeout");
        })).isInstanceOf(IdempotencyOutcomeUnknownException.class);

        var retryableReq = IdempotencyRequest.of("s", "k-retryable", CommandFingerprint.sha256("3"));
        assertThatThrownBy(() -> executor.executeRemote(retryableReq, SUMMARY_CODEC,
                RemoteExecutionOptions.<String>defaults().retryableIf(IllegalArgumentException.class::isInstance),
                () -> {
                    throw new IllegalArgumentException("bad input");
                })).isInstanceOf(IllegalArgumentException.class);

        // Before expiry: nothing purged.
        assertThat(executor.purgeExpired(10)).isZero();

        // After expiry: COMPLETED and FAILED_RETRYABLE purged; OUTCOME_UNKNOWN preserved!
        clock.advance(Duration.ofMinutes(11));
        assertThat(executor.purgeExpired(10)).isEqualTo(2);
        assertThat(store.find(completedReq.scope(), completedReq.key())).isEmpty();
        assertThat(store.find(retryableReq.scope(), retryableReq.key())).isEmpty();
        assertThat(store.find(unknownReq.scope(), unknownReq.key())).isPresent();
    }

    @Test
    void modeBVoidSupportsReconciliationAndReplay() {
        var store = new InMemoryIdempotencyStore();
        var tx = new RecordingTransactionRunner();
        var executor = new IdempotencyExecutor(store, tx);
        var request = IdempotencyRequest.of("ci.remote.notify", "n-1", CommandFingerprint.sha256("notify"));
        var counter = new AtomicReference<>(0);

        executor.executeRemoteVoid(request, () -> counter.set(counter.get() + 1));
        executor.executeRemoteVoid(request, () -> counter.set(counter.get() + 1));

        assertThat(counter.get()).isEqualTo(1);
    }
}
