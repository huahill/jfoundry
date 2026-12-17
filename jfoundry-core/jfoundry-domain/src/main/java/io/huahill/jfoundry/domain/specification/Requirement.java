package io.huahill.jfoundry.domain.specification;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/// A specification paired with the rejection code for one use of the rule.
/// The same specification can explain different decisions in different contexts.
public interface Requirement<T> {

    String code();

    Specification<? super T> specification();

    static <T> Requirement<T> of(String code, Specification<? super T> specification) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("A requirement needs a non-blank code");
        }
        record Rule<T>(String code, Specification<? super T> specification) implements Requirement<T> {}
        return new Rule<>(code, Objects.requireNonNull(specification, "specification"));
    }

    /// Checks rules in list order and stops on the first rejection. An empty list passes.
    /// Exceptions from specifications propagate to the caller.
    static <T> Optional<String> firstRejection(T candidate, List<? extends Requirement<? super T>> rules) {
        Objects.requireNonNull(candidate, "candidate");
        for (var rule : rules) {
            if (!rule.specification().isSatisfiedBy(candidate)) {
                return Optional.of(rule.code());
            }
        }
        return Optional.empty();
    }
}
