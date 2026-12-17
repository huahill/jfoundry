package io.huahill.jfoundry.test;

import io.huahill.jfoundry.domain.statemachine.StateMachineBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

class StateMachineDiagramTest {
    enum State { OPEN, CLOSED }
    enum Event { EDIT, CLOSE }

    @Test
    void exportsEdgesInDeclarationOrderWithoutEvaluatingRules() {
        var machine = StateMachineBuilder.<State, Event, Object>builder()
                .from(State.OPEN).on(Event.EDIT).to(State.OPEN)
                .from(State.OPEN).on(Event.CLOSE).when(value -> fail("unexpected evaluation")).to(State.CLOSED)
                .build();
        assertEquals("""
                stateDiagram-v2
                    OPEN --> OPEN : EDIT
                    OPEN --> CLOSED : CLOSE
                """, StateMachineDiagram.mermaid(machine));
    }
}
