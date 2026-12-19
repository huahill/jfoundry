package io.huahill.jfoundry.domain.statemachine;

import java.util.List;
import java.util.Objects;

/// A declared edge. Conditions are evaluated in order with short-circuit AND semantics.
public record Transition<S, E, C>(S source, E event, S target, List<TransitionCondition<C>> conditions) {

    public Transition {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(target, "target");
        conditions = List.copyOf(conditions);
    }
}
