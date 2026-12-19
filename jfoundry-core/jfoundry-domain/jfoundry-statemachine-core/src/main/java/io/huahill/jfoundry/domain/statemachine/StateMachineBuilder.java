package io.huahill.jfoundry.domain.statemachine;

import io.huahill.jfoundry.domain.specification.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// Collects transitions until build creates an independent snapshot. Use on one thread.
public final class StateMachineBuilder<S, E, C> {

    private final List<Transition<S, E, C>> transitions = new ArrayList<>();

    private StateMachineBuilder() {}

    public static <S, E, C> StateMachineBuilder<S, E, C> builder() {
        return new StateMachineBuilder<>();
    }

    public Source from(S source) {
        return new Source(Objects.requireNonNull(source, "source"));
    }

    public StateMachine<S, E, C> build() {
        return new StateMachine<>(transitions);
    }

    public final class Source {
        private final S source;

        private Source(S source) {
            this.source = source;
        }

        public Edge on(E event) {
            return new Edge(source, Objects.requireNonNull(event, "event"));
        }
    }

    public final class Edge {
        private final S source;
        private final E event;
        private final List<TransitionCondition<C>> conditions = new ArrayList<>();

        private Edge(S source, E event) {
            this.source = source;
            this.event = event;
        }

        public Edge when(Specification<C> rule) {
            return when("statemachine.condition.rejected", rule);
        }

        /// Appends a guard. The first failing guard determines the rejection code.
        public Edge when(String code, Specification<C> rule) {
            conditions.add(new TransitionCondition<>(code, rule));
            return this;
        }

        public StateMachineBuilder<S, E, C> to(S target) {
            transitions.add(new Transition<>(source, event, target, conditions));
            return StateMachineBuilder.this;
        }
    }
}
