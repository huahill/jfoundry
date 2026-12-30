package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/// Thread-safe in-memory {@link IdempotencyStore} implementation for unit tests and lightweight harnesses.
public final class InMemoryIdempotencyStore implements IdempotencyStore {

    private static final String LEASE_EXPIRED_CODE = "LEASE_EXPIRED";
    private static final String LEASE_EXPIRED_MESSAGE =
            "Previous remote execution lease expired before settlement";

    private record CompositeKey(IdempotencyScope scope, IdempotencyKey key) {
    }

    private final ConcurrentHashMap<CompositeKey, IdempotencyRecord> records = new ConcurrentHashMap<>();

    @Override
    public IdempotencyClaim claim(IdempotencyScope scope,
                                  IdempotencyKey key,
                                  CommandFingerprint fingerprint,
                                  Instant now,
                                  Duration leaseDuration,
                                  @Nullable Instant expiresAt,
                                  IdempotencyClaimMode mode) {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(fingerprint, "fingerprint must not be null");
        Objects.requireNonNull(now, "now must not be null");
        Objects.requireNonNull(leaseDuration, "leaseDuration must not be null");
        Objects.requireNonNull(mode, "mode must not be null");
        if (!leaseDuration.isPositive()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }

        CompositeKey compositeKey = new CompositeKey(scope, key);
        IdempotencyClaim[] result = new IdempotencyClaim[1];

        records.compute(compositeKey, (ignored, existing) -> {
            if (existing == null) {
                String token = UUID.randomUUID().toString();
                IdempotencyRecord fresh = new IdempotencyRecord(
                        scope, key, fingerprint, IdempotencyStatus.IN_PROGRESS, token,
                        null, null, null, null, now, now, now.plus(leaseDuration), expiresAt);
                result[0] = IdempotencyClaim.acquired(token, fresh);
                return fresh;
            }
            if (!existing.matchesFingerprint(fingerprint)) {
                result[0] = IdempotencyClaim.fingerprintConflict(existing);
                return existing;
            }
            return switch (existing.status()) {
                case COMPLETED -> {
                    result[0] = IdempotencyClaim.completed(existing);
                    yield existing;
                }
                case OUTCOME_UNKNOWN -> {
                    result[0] = IdempotencyClaim.outcomeUnknown(existing);
                    yield existing;
                }
                case FAILED_RETRYABLE -> {
                    String token = UUID.randomUUID().toString();
                    IdempotencyRecord retried = new IdempotencyRecord(
                            scope, key, fingerprint, IdempotencyStatus.IN_PROGRESS, token,
                            null, null, null, null, existing.createdAt(), now, now.plus(leaseDuration), expiresAt);
                    result[0] = IdempotencyClaim.acquired(token, retried);
                    yield retried;
                }
                case IN_PROGRESS -> {
                    if (!existing.isLeaseExpired(now)) {
                        result[0] = IdempotencyClaim.inProgress(existing);
                        yield existing;
                    }
                    if (mode == IdempotencyClaimMode.LOCAL) {
                        String token = UUID.randomUUID().toString();
                        IdempotencyRecord reclaimed = new IdempotencyRecord(
                                scope, key, fingerprint, IdempotencyStatus.IN_PROGRESS, token,
                                null, null, null, null, existing.createdAt(), now, now.plus(leaseDuration), expiresAt);
                        result[0] = IdempotencyClaim.acquired(token, reclaimed);
                        yield reclaimed;
                    }
                    IdempotencyRecord escalated = new IdempotencyRecord(
                            scope, key, fingerprint, IdempotencyStatus.OUTCOME_UNKNOWN, null,
                            null, null, LEASE_EXPIRED_CODE, LEASE_EXPIRED_MESSAGE,
                            existing.createdAt(), now, null, existing.expiresAt());
                    result[0] = IdempotencyClaim.outcomeUnknown(escalated);
                    yield escalated;
                }
            };
        });
        return Objects.requireNonNull(result[0]);
    }

    @Override
    public Optional<IdempotencyRecord> find(IdempotencyScope scope, IdempotencyKey key) {
        return Optional.ofNullable(records.get(new CompositeKey(
                Objects.requireNonNull(scope, "scope must not be null"),
                Objects.requireNonNull(key, "key must not be null"))));
    }

    @Override
    public boolean markCompleted(IdempotencyScope scope,
                                 IdempotencyKey key,
                                 String claimToken,
                                 @Nullable String resultPayload,
                                 @Nullable String resultType,
                                 Instant now,
                                 @Nullable Instant expiresAt) {
        return transitionInProgress(scope, key, claimToken, existing -> new IdempotencyRecord(
                existing.scope(), existing.key(), existing.fingerprint(), IdempotencyStatus.COMPLETED, null,
                resultPayload, resultType, null, null, existing.createdAt(), now, null, expiresAt));
    }

    @Override
    public boolean markFailedRetryable(IdempotencyScope scope,
                                       IdempotencyKey key,
                                       String claimToken,
                                       @Nullable String errorCode,
                                       @Nullable String errorMessage,
                                       Instant now) {
        return transitionInProgress(scope, key, claimToken, existing -> new IdempotencyRecord(
                existing.scope(), existing.key(), existing.fingerprint(), IdempotencyStatus.FAILED_RETRYABLE, null,
                null, null, errorCode, errorMessage, existing.createdAt(), now, null, existing.expiresAt()));
    }

    @Override
    public boolean markOutcomeUnknown(IdempotencyScope scope,
                                      IdempotencyKey key,
                                      String claimToken,
                                      @Nullable String errorCode,
                                      @Nullable String errorMessage,
                                      Instant now) {
        return transitionInProgress(scope, key, claimToken, existing -> new IdempotencyRecord(
                existing.scope(), existing.key(), existing.fingerprint(), IdempotencyStatus.OUTCOME_UNKNOWN, null,
                null, null, errorCode, errorMessage, existing.createdAt(), now, null, existing.expiresAt()));
    }

    @Override
    public boolean reconcileCompleted(IdempotencyScope scope,
                                      IdempotencyKey key,
                                      CommandFingerprint fingerprint,
                                      @Nullable String resultPayload,
                                      @Nullable String resultType,
                                      Instant now,
                                      @Nullable Instant expiresAt) {
        boolean[] updated = new boolean[1];
        records.computeIfPresent(new CompositeKey(scope, key), (ignored, existing) -> {
            if (existing.status() != IdempotencyStatus.OUTCOME_UNKNOWN || !existing.matchesFingerprint(fingerprint)) {
                return existing;
            }
            updated[0] = true;
            return new IdempotencyRecord(
                    existing.scope(), existing.key(), existing.fingerprint(), IdempotencyStatus.COMPLETED, null,
                    resultPayload, resultType, null, null, existing.createdAt(), now, null, expiresAt);
        });
        return updated[0];
    }

    @Override
    public IdempotencyClaim claimReconciledRetry(IdempotencyScope scope,
                                                 IdempotencyKey key,
                                                 CommandFingerprint fingerprint,
                                                 Instant now,
                                                 Duration leaseDuration,
                                                 @Nullable Instant expiresAt) {
        if (!leaseDuration.isPositive()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }
        IdempotencyClaim[] result = new IdempotencyClaim[1];
        records.compute(new CompositeKey(scope, key), (ignored, existing) -> {
            if (existing == null) {
                String token = UUID.randomUUID().toString();
                IdempotencyRecord fresh = new IdempotencyRecord(
                        scope, key, fingerprint, IdempotencyStatus.IN_PROGRESS, token,
                        null, null, null, null, now, now, now.plus(leaseDuration), expiresAt);
                result[0] = IdempotencyClaim.acquired(token, fresh);
                return fresh;
            }
            if (!existing.matchesFingerprint(fingerprint)) {
                result[0] = IdempotencyClaim.fingerprintConflict(existing);
                return existing;
            }
            if (existing.status() == IdempotencyStatus.OUTCOME_UNKNOWN
                    || existing.status() == IdempotencyStatus.FAILED_RETRYABLE) {
                String token = UUID.randomUUID().toString();
                IdempotencyRecord retried = new IdempotencyRecord(
                        scope, key, fingerprint, IdempotencyStatus.IN_PROGRESS, token,
                        null, null, null, null, existing.createdAt(), now, now.plus(leaseDuration), expiresAt);
                result[0] = IdempotencyClaim.acquired(token, retried);
                return retried;
            }
            if (existing.status() == IdempotencyStatus.COMPLETED) {
                result[0] = IdempotencyClaim.completed(existing);
                return existing;
            }
            result[0] = IdempotencyClaim.inProgress(existing);
            return existing;
        });
        return Objects.requireNonNull(result[0]);
    }

    @Override
    public int purgeExpired(Instant now, int batchSize) {
        Objects.requireNonNull(now, "now must not be null");
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        List<IdempotencyRecord> candidates = new ArrayList<>();
        for (IdempotencyRecord record : records.values()) {
            if (isPurgeable(record, now)) {
                candidates.add(record);
            }
        }
        candidates.sort(Comparator.comparing(record -> Objects.requireNonNull(record.expiresAt())));
        int removed = 0;
        for (IdempotencyRecord candidate : candidates) {
            if (removed >= batchSize) {
                break;
            }
            CompositeKey compositeKey = new CompositeKey(candidate.scope(), candidate.key());
            boolean[] deleted = new boolean[1];
            records.computeIfPresent(compositeKey, (ignored, current) -> {
                if (isPurgeable(current, now)) {
                    deleted[0] = true;
                    return null;
                }
                return current;
            });
            if (deleted[0]) {
                removed++;
            }
        }
        return removed;
    }

    /// Removes a record directly, intended for simulating transaction rollback in non-transactional tests.
    public void remove(IdempotencyScope scope, IdempotencyKey key) {
        records.remove(new CompositeKey(scope, key));
    }

    private boolean transitionInProgress(IdempotencyScope scope,
                                         IdempotencyKey key,
                                         String claimToken,
                                         java.util.function.UnaryOperator<IdempotencyRecord> updater) {
        Objects.requireNonNull(claimToken, "claimToken must not be null");
        boolean[] updated = new boolean[1];
        records.computeIfPresent(new CompositeKey(scope, key), (ignored, existing) -> {
            if (existing.status() != IdempotencyStatus.IN_PROGRESS || !claimToken.equals(existing.claimToken())) {
                return existing;
            }
            updated[0] = true;
            return updater.apply(existing);
        });
        return updated[0];
    }

    private static boolean isPurgeable(IdempotencyRecord record, Instant now) {
        return (record.status() == IdempotencyStatus.COMPLETED
                || record.status() == IdempotencyStatus.FAILED_RETRYABLE)
                && record.expiresAt() != null
                && !record.expiresAt().isAfter(now);
    }
}
