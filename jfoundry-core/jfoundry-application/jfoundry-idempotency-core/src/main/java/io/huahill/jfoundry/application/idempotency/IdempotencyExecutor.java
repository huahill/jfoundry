package io.huahill.jfoundry.application.idempotency;

import io.huahill.jfoundry.application.transaction.TransactionOptions;
import io.huahill.jfoundry.application.transaction.TransactionPropagation;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Supplier;

/// Explicit application-layer executor providing Mode A (local transactional) and Mode B
/// (remote side-effect) command idempotency and failure-replay semantics.
public final class IdempotencyExecutor {

    public static final Duration DEFAULT_LEASE = Duration.ofSeconds(60);
    public static final Duration DEFAULT_RETENTION = Duration.ofDays(7);

    private static final int MAX_ERROR_MESSAGE_LENGTH = 2000;
    private static final TransactionOptions LOCAL_TX = TransactionOptions.defaults();
    private static final TransactionOptions SHORT_TX = TransactionOptions.builder()
            .propagation(TransactionPropagation.REQUIRES_NEW)
            .build();
    private static final TransactionOptions OUTSIDE_TX = TransactionOptions.builder()
            .propagation(TransactionPropagation.NOT_SUPPORTED)
            .build();

    private static final IdempotencyResultCodec<@Nullable Void> VOID_CODEC = new IdempotencyResultCodec<>() {
        @Override
        public String encode(@Nullable Void value) {
            return "";
        }

        @Override
        public @Nullable Void decode(String payload) {
            return null;
        }
    };

    private final IdempotencyStore store;
    private final TransactionRunner transactions;
    private final @Nullable IdempotencyPayloadSerializer payloadSerializer;
    private final Clock clock;
    private final Duration defaultLease;
    private final Duration defaultRetention;

    public IdempotencyExecutor(IdempotencyStore store, TransactionRunner transactions) {
        this(store, transactions, null, Clock.systemUTC(), DEFAULT_LEASE, DEFAULT_RETENTION);
    }

    public IdempotencyExecutor(IdempotencyStore store,
                               TransactionRunner transactions,
                               @Nullable IdempotencyPayloadSerializer payloadSerializer) {
        this(store, transactions, payloadSerializer, Clock.systemUTC(), DEFAULT_LEASE, DEFAULT_RETENTION);
    }

    public IdempotencyExecutor(IdempotencyStore store,
                               TransactionRunner transactions,
                               @Nullable IdempotencyPayloadSerializer payloadSerializer,
                               Clock clock,
                               Duration defaultLease,
                               Duration defaultRetention) {
        this.store = Objects.requireNonNull(store, "store must not be null");
        this.transactions = Objects.requireNonNull(transactions, "transactions must not be null");
        this.payloadSerializer = payloadSerializer;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.defaultLease = requirePositive(defaultLease, "defaultLease");
        this.defaultRetention = requirePositive(defaultRetention, "defaultRetention");
    }

    /// Mode A: executes a local transactional command sharing the caller's database transaction.
    ///
    /// Business writes inside {@code action} and the {@link IdempotencyStatus#COMPLETED} record commit
    /// or roll back atomically together.
    public <T> T executeLocal(IdempotencyRequest request,
                              IdempotencyResultCodec<T> codec,
                              Supplier<T> action) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(codec, "codec must not be null");
        Objects.requireNonNull(action, "action must not be null");
        return executeLocalInternal(request, codec, false, action);
    }

    /// Mode A: executes a local transactional command using the configured {@link IdempotencyPayloadSerializer}.
    public <T> T executeLocal(IdempotencyRequest request,
                              Class<T> resultType,
                              Supplier<T> action) {
        return executeLocal(request, codecFor(resultType), action);
    }

    /// Mode A: executes a void local transactional command sharing the caller's database transaction.
    public void executeLocalVoid(IdempotencyRequest request, Runnable action) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(action, "action must not be null");
        executeLocalInternal(request, VOID_CODEC, true, () -> {
            action.run();
            return null;
        });
    }

    /// Mode B: executes a command with external remote side effects outside any database transaction.
    ///
    /// Transaction 1 atomically records {@link IdempotencyStatus#IN_PROGRESS}; {@code action} runs outside
    /// database transactions; Transaction 2 settles the outcome to {@link IdempotencyStatus#COMPLETED},
    /// {@link IdempotencyStatus#FAILED_RETRYABLE}, or {@link IdempotencyStatus#OUTCOME_UNKNOWN}.
    public <T> T executeRemote(IdempotencyRequest request,
                               IdempotencyResultCodec<T> codec,
                               Supplier<T> action) {
        return executeRemote(request, codec, RemoteExecutionOptions.defaults(),
                () -> RemoteExecutionResult.completed(action.get()));
    }

    /// Mode B: executes a remote side-effect command using the configured {@link IdempotencyPayloadSerializer}.
    public <T> T executeRemote(IdempotencyRequest request,
                               Class<T> resultType,
                               Supplier<T> action) {
        return executeRemote(request, codecFor(resultType), RemoteExecutionOptions.defaults(),
                () -> RemoteExecutionResult.completed(action.get()));
    }

    /// Mode B: executes a remote side-effect command with explicit failure classification and optional reconciliation.
    public <T> T executeRemote(IdempotencyRequest request,
                               Class<T> resultType,
                               RemoteExecutionOptions<T> options,
                               Supplier<T> action) {
        Objects.requireNonNull(action, "action must not be null");
        return executeRemote(request, codecFor(resultType), options,
                () -> RemoteExecutionResult.completed(action.get()));
    }

    /// Mode B: executes a remote side-effect command returning an explicit {@link RemoteExecutionResult}.
    public <T> T executeRemote(IdempotencyRequest request,
                               IdempotencyResultCodec<T> codec,
                               RemoteExecutionOptions<T> options,
                               Supplier<RemoteExecutionResult<T>> action) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(codec, "codec must not be null");
        Objects.requireNonNull(options, "options must not be null");
        Objects.requireNonNull(action, "action must not be null");
        return executeRemoteInternal(request, codec, options, false, action);
    }

    /// Mode B: executes a void remote side-effect command outside database transactions.
    public void executeRemoteVoid(IdempotencyRequest request, Runnable action) {
        executeRemoteVoid(request, RemoteExecutionOptions.defaults(), action);
    }

    /// Mode B: executes a void remote side-effect command with explicit options.
    public void executeRemoteVoid(IdempotencyRequest request,
                                  RemoteExecutionOptions<@Nullable Void> options,
                                  Runnable action) {
        Objects.requireNonNull(request, "request must not be null");
        Objects.requireNonNull(options, "options must not be null");
        Objects.requireNonNull(action, "action must not be null");
        executeRemoteInternal(request, VOID_CODEC, options, true, () -> {
            action.run();
            return RemoteExecutionResult.completed(null);
        });
    }

    /// Deletes up to {@code batchSize} expired terminal records from the underlying store.
    public int purgeExpired(int batchSize) {
        return transactions.call(SHORT_TX, () -> store.purgeExpired(clock.instant(), batchSize));
    }

    private <T> T executeLocalInternal(IdempotencyRequest request,
                                       IdempotencyResultCodec<T> codec,
                                       boolean voidCommand,
                                       Supplier<T> action) {
        Duration lease = effectiveLease(request);
        Duration retention = effectiveRetention(request);

        return transactions.call(LOCAL_TX, () -> {
            Instant now = clock.instant();
            Instant expiresAt = now.plus(retention);
            IdempotencyClaim claim = store.claim(
                    request.scope(), request.key(), request.fingerprint(),
                    now, lease, expiresAt, IdempotencyClaimMode.LOCAL);

            return switch (claim.outcome()) {
                case FINGERPRINT_CONFLICT -> throw new IdempotencyConflictException(request.scope(), request.key());
                case COMPLETED -> decodeReplay(Objects.requireNonNull(claim.record()), codec, voidCommand);
                case IN_PROGRESS -> throw new IdempotencyInProgressException(
                        request.scope(), request.key(), Objects.requireNonNull(claim.record()).leaseExpiresAt());
                case OUTCOME_UNKNOWN -> {
                    IdempotencyRecord record = Objects.requireNonNull(claim.record());
                    throw new IdempotencyOutcomeUnknownException(
                            request.scope(), request.key(), record.errorCode(), record.errorMessage());
                }
                case ACQUIRED -> {
                    String claimToken = Objects.requireNonNull(claim.claimToken());
                    T result = action.get();
                    String payload = encodeResult(result, codec, voidCommand);
                    String resultType = resultTypeOf(codec, voidCommand);
                    Instant completedAt = clock.instant();
                    boolean marked = store.markCompleted(
                            request.scope(), request.key(), claimToken,
                            payload, resultType, completedAt, completedAt.plus(retention));
                    if (!marked) {
                        throw new IllegalStateException("Idempotency ownership was lost before local commit");
                    }
                    yield result;
                }
            };
        });
    }

    private <T> T executeRemoteInternal(IdempotencyRequest request,
                                        IdempotencyResultCodec<T> codec,
                                        RemoteExecutionOptions<T> options,
                                        boolean voidCommand,
                                        Supplier<RemoteExecutionResult<T>> action) {
        Duration lease = effectiveLease(request);
        Duration retention = effectiveRetention(request);

        // Transaction 1: atomically claim IN_PROGRESS or inspect existing state.
        IdempotencyClaim claim = transactions.call(SHORT_TX, () -> {
            Instant now = clock.instant();
            return store.claim(
                    request.scope(), request.key(), request.fingerprint(),
                    now, lease, now.plus(retention), IdempotencyClaimMode.REMOTE);
        });

        String claimToken = null;
        switch (claim.outcome()) {
            case FINGERPRINT_CONFLICT -> throw new IdempotencyConflictException(request.scope(), request.key());
            case COMPLETED -> {
                return decodeReplay(Objects.requireNonNull(claim.record()), codec, voidCommand);
            }
            case IN_PROGRESS -> throw new IdempotencyInProgressException(
                    request.scope(), request.key(), Objects.requireNonNull(claim.record()).leaseExpiresAt());
            case OUTCOME_UNKNOWN -> {
                IdempotencyRecord unknownRecord = Objects.requireNonNull(claim.record());
                IdempotencyReconciler<T> reconciler = options.reconciler();
                if (reconciler == null) {
                    throw new IdempotencyOutcomeUnknownException(
                            request.scope(), request.key(), unknownRecord.errorCode(), unknownRecord.errorMessage());
                }
                ReconciliationOutcome<T> reconciliation = runReconcilerOutsideTransaction(request, reconciler, unknownRecord);
                switch (reconciliation) {
                    case ReconciliationOutcome.ConfirmedCompleted<T> confirmed -> {
                        String payload = encodeResult(confirmed.result(), codec, voidCommand);
                        String resultType = resultTypeOf(codec, voidCommand);
                        transactions.run(SHORT_TX, () -> {
                            Instant settledAt = clock.instant();
                            store.reconcileCompleted(
                                    request.scope(), request.key(), request.fingerprint(),
                                    payload, resultType, settledAt, settledAt.plus(retention));
                        });
                        return confirmed.result();
                    }
                    case ReconciliationOutcome.StillUnknown<T> stillUnknown ->
                            throw new IdempotencyOutcomeUnknownException(
                                    request.scope(), request.key(),
                                    stillUnknown.errorCode() != null ? stillUnknown.errorCode() : unknownRecord.errorCode(),
                                    stillUnknown.detail() != null ? stillUnknown.detail() : unknownRecord.errorMessage());
                    case ReconciliationOutcome.ConfirmedNotExecuted<T> ignored -> {
                        IdempotencyClaim retryClaim = transactions.call(SHORT_TX, () -> {
                            Instant retryAt = clock.instant();
                            return store.claimReconciledRetry(
                                    request.scope(), request.key(), request.fingerprint(),
                                    retryAt, lease, retryAt.plus(retention));
                        });
                        switch (retryClaim.outcome()) {
                            case ACQUIRED -> claimToken = Objects.requireNonNull(retryClaim.claimToken());
                            case COMPLETED -> {
                                return decodeReplay(Objects.requireNonNull(retryClaim.record()), codec, voidCommand);
                            }
                            case FINGERPRINT_CONFLICT ->
                                    throw new IdempotencyConflictException(request.scope(), request.key());
                            case IN_PROGRESS -> throw new IdempotencyInProgressException(
                                    request.scope(), request.key(),
                                    Objects.requireNonNull(retryClaim.record()).leaseExpiresAt());
                            case OUTCOME_UNKNOWN -> {
                                IdempotencyRecord current = Objects.requireNonNull(retryClaim.record());
                                throw new IdempotencyOutcomeUnknownException(
                                        request.scope(), request.key(), current.errorCode(), current.errorMessage());
                            }
                        }
                    }
                }
            }
            case ACQUIRED -> claimToken = Objects.requireNonNull(claim.claimToken());
        }

        final String acquiredToken = Objects.requireNonNull(claimToken, "claimToken must not be null");

        // Outside database transaction: perform the external remote side effect.
        RemoteExecutionResult<T> outcome;
        try {
            outcome = transactions.call(OUTSIDE_TX, () -> {
                try {
                    return Objects.requireNonNull(action.get(), "Remote execution result must not be null");
                } catch (RuntimeException failure) {
                    if (options.retryableFailureClassifier().test(failure)) {
                        return RemoteExecutionResult.retryableFailure(
                                failure.getClass().getSimpleName(),
                                truncate(failure.getMessage()),
                                failure);
                    }
                    return RemoteExecutionResult.outcomeUnknown(
                            failure.getClass().getSimpleName(),
                            truncate(failure.getMessage()),
                            failure);
                }
            });
        } catch (Error error) {
            try {
                transactions.run(SHORT_TX, () -> store.markOutcomeUnknown(
                        request.scope(), request.key(), acquiredToken,
                        error.getClass().getSimpleName(), truncate(error.getMessage()), clock.instant()));
            } catch (Throwable settlementFailure) {
                error.addSuppressed(settlementFailure);
            }
            throw error;
        }

        // Transaction 2: settle the remote execution result.
        return switch (outcome) {
            case RemoteExecutionResult.Completed<T> completed -> {
                String payload = encodeResult(completed.result(), codec, voidCommand);
                String resultType = resultTypeOf(codec, voidCommand);
                transactions.run(SHORT_TX, () -> {
                    Instant completedAt = clock.instant();
                    boolean marked = store.markCompleted(
                            request.scope(), request.key(), acquiredToken,
                            payload, resultType, completedAt, completedAt.plus(retention));
                    if (!marked) {
                        throw new IllegalStateException("Idempotency ownership was lost before remote settlement");
                    }
                });
                yield completed.result();
            }
            case RemoteExecutionResult.RetryableFailure<T> retryable -> {
                RuntimeException toThrow = retryable.exceptionToThrow();
                try {
                    transactions.run(SHORT_TX, () -> store.markFailedRetryable(
                            request.scope(), request.key(), acquiredToken,
                            retryable.errorCode(), truncate(retryable.errorMessage()), clock.instant()));
                } catch (RuntimeException settlementFailure) {
                    toThrow.addSuppressed(settlementFailure);
                }
                throw toThrow;
            }
            case RemoteExecutionResult.OutcomeUnknown<T> unknown -> {
                IdempotencyOutcomeUnknownException toThrow = new IdempotencyOutcomeUnknownException(
                        request.scope(), request.key(),
                        unknown.errorCode(), truncate(unknown.errorMessage()), unknown.cause());
                try {
                    transactions.run(SHORT_TX, () -> store.markOutcomeUnknown(
                            request.scope(), request.key(), acquiredToken,
                            unknown.errorCode(), truncate(unknown.errorMessage()), clock.instant()));
                } catch (RuntimeException settlementFailure) {
                    toThrow.addSuppressed(settlementFailure);
                }
                throw toThrow;
            }
        };
    }

    private <T> ReconciliationOutcome<T> runReconcilerOutsideTransaction(IdempotencyRequest request,
                                                                         IdempotencyReconciler<T> reconciler,
                                                                         IdempotencyRecord unknownRecord) {
        return transactions.call(OUTSIDE_TX, () -> {
            try {
                return Objects.requireNonNull(
                        reconciler.reconcile(unknownRecord),
                        "ReconciliationOutcome must not be null");
            } catch (RuntimeException failure) {
                throw new IdempotencyOutcomeUnknownException(
                        request.scope(), request.key(),
                        "RECONCILIATION_FAILED", truncate(failure.getMessage()), failure);
            }
        });
    }

    private <T> IdempotencyResultCodec<T> codecFor(Class<T> resultType) {
        Objects.requireNonNull(resultType, "resultType must not be null");
        if (payloadSerializer == null) {
            throw new IllegalStateException(
                    "No IdempotencyPayloadSerializer configured; supply an explicit IdempotencyResultCodec or configure a serializer");
        }
        return IdempotencyResultCodec.from(payloadSerializer, resultType);
    }

    private <T> T decodeReplay(IdempotencyRecord record, IdempotencyResultCodec<T> codec, boolean voidCommand) {
        if (voidCommand || record.resultPayload() == null) {
            return null;
        }
        return codec.decode(record.resultPayload());
    }

    private <T> @Nullable String encodeResult(@Nullable T result, IdempotencyResultCodec<T> codec, boolean voidCommand) {
        if (voidCommand || result == null) {
            return null;
        }
        return codec.encode(result);
    }

    private static @Nullable String resultTypeOf(IdempotencyResultCodec<?> codec, boolean voidCommand) {
        if (voidCommand) {
            return null;
        }
        String type = codec.resultType();
        return (type == null || type.isBlank()) ? null : type;
    }

    private Duration effectiveLease(IdempotencyRequest request) {
        return request.leaseDuration() != null ? request.leaseDuration() : defaultLease;
    }

    private Duration effectiveRetention(IdempotencyRequest request) {
        return request.retentionDuration() != null ? request.retentionDuration() : defaultRetention;
    }

    private static Duration requirePositive(Duration duration, String name) {
        Objects.requireNonNull(duration, name + " must not be null");
        if (!duration.isPositive()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return duration;
    }

    private static @Nullable String truncate(@Nullable String value) {
        if (value == null || value.length() <= MAX_ERROR_MESSAGE_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_ERROR_MESSAGE_LENGTH);
    }
}
