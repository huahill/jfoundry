package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/// Result of an atomic claim attempt on {@link IdempotencyStore}.
public record IdempotencyClaim(
        IdempotencyClaimOutcome outcome,
        @Nullable String claimToken,
        @Nullable IdempotencyRecord record
) {

    public IdempotencyClaim {
        Objects.requireNonNull(outcome, "outcome must not be null");
        if (outcome == IdempotencyClaimOutcome.ACQUIRED && (claimToken == null || claimToken.isBlank())) {
            throw new IllegalArgumentException("ACQUIRED claim must carry a non-blank claimToken");
        }
        if (outcome != IdempotencyClaimOutcome.ACQUIRED && record == null) {
            throw new IllegalArgumentException(outcome + " claim must include the existing record");
        }
    }

    public static IdempotencyClaim acquired(String claimToken, IdempotencyRecord record) {
        return new IdempotencyClaim(IdempotencyClaimOutcome.ACQUIRED, claimToken,
                Objects.requireNonNull(record, "record must not be null"));
    }

    public static IdempotencyClaim completed(IdempotencyRecord record) {
        return new IdempotencyClaim(IdempotencyClaimOutcome.COMPLETED, null, record);
    }

    public static IdempotencyClaim inProgress(IdempotencyRecord record) {
        return new IdempotencyClaim(IdempotencyClaimOutcome.IN_PROGRESS, null, record);
    }

    public static IdempotencyClaim fingerprintConflict(IdempotencyRecord record) {
        return new IdempotencyClaim(IdempotencyClaimOutcome.FINGERPRINT_CONFLICT, null, record);
    }

    public static IdempotencyClaim outcomeUnknown(IdempotencyRecord record) {
        return new IdempotencyClaim(IdempotencyClaimOutcome.OUTCOME_UNKNOWN, null, record);
    }

    public boolean isAcquired() {
        return outcome == IdempotencyClaimOutcome.ACQUIRED;
    }
}
