package io.huahill.jfoundry.test;

import io.huahill.jfoundry.domain.statemachine.StateMachine;

/// Renders an enum-based machine for documentation and snapshot tests.
public final class StateMachineDiagram {
    private StateMachineDiagram() {}

    /// Uses stable enum names. Guards are never called and no initial or terminal states are inferred.
    public static <S extends Enum<S>, E extends Enum<E>, C> String mermaid(StateMachine<S, E, C> machine) {
        var diagram = new StringBuilder("stateDiagram-v2\n");
        for (var edge : machine.transitions()) {
            diagram.append("    ").append(edge.source().name())
                    .append(" --> ").append(edge.target().name())
                    .append(" : ").append(edge.event().name()).append('\n');
        }
        return diagram.toString();
    }
}
