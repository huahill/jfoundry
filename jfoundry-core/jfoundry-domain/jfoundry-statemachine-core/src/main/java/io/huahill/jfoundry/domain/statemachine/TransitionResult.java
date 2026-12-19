package io.huahill.jfoundry.domain.statemachine;

import io.huahill.jfoundry.domain.exception.DomainRuleViolationException;
import io.huahill.jfoundry.domain.exception.DomainStateException;

import java.util.Objects;
import java.util.Optional;

/// A decision without side effects. Only an accepted decision contains a target state.
public sealed interface TransitionResult<S> {

    boolean allowed();

    Optional<String> rejectionCode();

    /// Returns the new state or raises the corresponding domain failure.
    S targetOrThrow();

    record Accepted<S>(S target) implements TransitionResult<S> {
        public Accepted {
            Objects.requireNonNull(target, "target");
        }

        @Override
        public boolean allowed() {
            return true;
        }

        @Override
        public Optional<String> rejectionCode() {
            return Optional.empty();
        }

        @Override
        public S targetOrThrow() {
            return target;
        }
    }

    enum Failure {
        UNDEFINED_TRANSITION,
        CONDITION_REJECTED
    }

    record Rejected<S>(Failure failure, String code) implements TransitionResult<S> {
        public Rejected {
            Objects.requireNonNull(failure, "failure");
            if (code == null || code.isBlank()) {
                throw new IllegalArgumentException("A rejection needs a non-blank code");
            }
        }

        @Override
        public boolean allowed() {
            return false;
        }

        @Override
        public Optional<String> rejectionCode() {
            return Optional.of(code);
        }

        @Override
        public S targetOrThrow() {
            // The one-argument constructors take a literal message, not a problem code.
            throw switch (failure) {
                case UNDEFINED_TRANSITION -> new DomainStateException(code, new Object[0]);
                case CONDITION_REJECTED -> new DomainRuleViolationException(code, new Object[0]);
            };
        }
    }
}
