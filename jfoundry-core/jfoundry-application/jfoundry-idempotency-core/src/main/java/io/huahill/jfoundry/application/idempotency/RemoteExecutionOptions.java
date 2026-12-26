package io.huahill.jfoundry.application.idempotency;

import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Predicate;

/// Configuration options for Mode B (remote side-effect) idempotent execution.
///
/// By default, unhandled runtime exceptions during remote execution are conservatively classified as
/// {@link IdempotencyStatus#OUTCOME_UNKNOWN} so blind retries never duplicate remote side effects.
public final class RemoteExecutionOptions<T> {

    private static final Predicate<RuntimeException> NEVER_RETRYABLE = exception -> false;

    private final Predicate<RuntimeException> retryableFailureClassifier;
    private final @Nullable IdempotencyReconciler<T> reconciler;

    private RemoteExecutionOptions(Predicate<RuntimeException> retryableFailureClassifier,
                                   @Nullable IdempotencyReconciler<T> reconciler) {
        this.retryableFailureClassifier = Objects.requireNonNull(
                retryableFailureClassifier, "retryableFailureClassifier must not be null");
        this.reconciler = reconciler;
    }

    /// Returns default options: no exception is automatically treated as retryable and no reconciler is attached.
    public static <T> RemoteExecutionOptions<T> defaults() {
        return new RemoteExecutionOptions<>(NEVER_RETRYABLE, null);
    }

    /// Returns a copy that marks exceptions matching {@code classifier} as {@link IdempotencyStatus#FAILED_RETRYABLE}.
    public RemoteExecutionOptions<T> retryableIf(Predicate<RuntimeException> classifier) {
        Objects.requireNonNull(classifier, "classifier must not be null");
        return new RemoteExecutionOptions<>(classifier, reconciler);
    }

    /// Returns a copy with a reconciliation hook for {@link IdempotencyStatus#OUTCOME_UNKNOWN} records.
    public RemoteExecutionOptions<T> reconciler(IdempotencyReconciler<T> reconciler) {
        Objects.requireNonNull(reconciler, "reconciler must not be null");
        return new RemoteExecutionOptions<>(retryableFailureClassifier, reconciler);
    }

    public Predicate<RuntimeException> retryableFailureClassifier() {
        return retryableFailureClassifier;
    }

    public @Nullable IdempotencyReconciler<T> reconciler() {
        return reconciler;
    }
}
