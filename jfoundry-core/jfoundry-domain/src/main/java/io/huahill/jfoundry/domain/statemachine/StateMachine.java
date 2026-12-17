package io.huahill.jfoundry.domain.statemachine;

import io.huahill.jfoundry.domain.specification.Requirement;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/// A deterministic transition table. The caller owns the current state, context, and all mutation.
/// Use stable state/event keys and pure, thread-safe specifications when sharing a machine.
public final class StateMachine<S, E, C> {

    private final List<Transition<S, E, C>> transitions;
    private final Map<S, Map<E, Transition<S, E, C>>> bySource = new LinkedHashMap<>();

    StateMachine(List<Transition<S, E, C>> transitions) {
        this.transitions = List.copyOf(transitions);
        for (var edge : this.transitions) {
            var outgoing = bySource.computeIfAbsent(edge.source(), ignored -> new LinkedHashMap<>());
            if (outgoing.putIfAbsent(edge.event(), edge) != null) {
                throw new IllegalArgumentException("Duplicate transition from " + edge.source() + " on " + edge.event());
            }
        }
    }

    /// Evaluates one event without mutating the candidate or catching exceptions from application rules.
    public TransitionResult<S> tryFire(S state, E event, C context) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(context, "context");
        var edge = bySource.getOrDefault(state, Map.of()).get(event);
        if (edge == null) {
            return new TransitionResult.Rejected<>(TransitionResult.Failure.UNDEFINED_TRANSITION,
                    "statemachine.transition.undefined");
        }
        var rejection = Requirement.firstRejection(context, edge.conditions());
        if (rejection.isPresent()) {
            return new TransitionResult.Rejected<>(TransitionResult.Failure.CONDITION_REJECTED, rejection.orElseThrow());
        }
        return new TransitionResult.Accepted<>(edge.target());
    }

    public S fire(S state, E event, C context) {
        return tryFire(state, event, context).targetOrThrow();
    }

    public boolean canFire(S state, E event, C context) {
        return tryFire(state, event, context).allowed();
    }

    /// Returns the currently allowed events in declaration order. Recheck when executing the command.
    public Set<E> availableEvents(S state, C context) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(context, "context");
        Set<E> events = new LinkedHashSet<>();
        for (E event : bySource.getOrDefault(state, Map.of()).keySet()) {
            if (canFire(state, event, context)) {
                events.add(event);
            }
        }
        return Collections.unmodifiableSet(events);
    }

    /// Immutable declaration-order snapshot suitable for tables and diagram exporters.
    public List<Transition<S, E, C>> transitions() {
        return transitions;
    }

    /// Structural reachability including the initial state. No guard executes.
    public Set<S> reachableFrom(S initial) {
        Set<S> visited = new LinkedHashSet<>();
        var pending = new ArrayDeque<S>();
        pending.add(initial);
        while (!pending.isEmpty()) {
            S state = pending.removeFirst();
            if (visited.add(state)) {
                for (var edge : bySource.getOrDefault(state, Map.of()).values()) {
                    pending.addLast(edge.target());
                }
            }
        }
        return Collections.unmodifiableSet(visited);
    }
}
