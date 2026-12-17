package io.huahill.jfoundry.domain.statemachine;

import io.huahill.jfoundry.domain.specification.Specification;

import java.util.Objects;

/// An in-memory rule paired with the rejection code for this particular transition.
public record TransitionCondition<C>(String code, Specification<C> specification) {

    public TransitionCondition {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("A transition condition needs a non-blank code");
        }
        Objects.requireNonNull(specification, "specification");
    }
}
