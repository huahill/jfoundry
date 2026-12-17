package io.huahill.jfoundry.domain.statemachine;

import io.huahill.jfoundry.domain.exception.DomainRuleViolationException;
import io.huahill.jfoundry.domain.exception.DomainStateException;
import io.huahill.jfoundry.domain.specification.Specification;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StateMachineTest {
    record Request(boolean paid, boolean held) {}

    private static final Specification<Request> PAID = Request::paid;
    private static final Specification<Request> HELD = Request::held;
    private static final Request VALID = new Request(true, false);

    @Test
    void guardsAreOrderedAndReportTheFirstRejectionExactlyOnce() {
        AtomicInteger calls = new AtomicInteger();
        var machine = StateMachineBuilder.<String, String, Request>builder()
                .from("open").on("ship")
                .when("payment.required", PAID)
                .when("order.held", request -> {
                    calls.incrementAndGet();
                    return !request.held();
                }).to("sent").build();
        var unpaid = machine.tryFire("open", "ship", new Request(false, true));
        assertFalse(unpaid.allowed());
        assertEquals("payment.required", unpaid.rejectionCode().orElseThrow());
        assertEquals(0, calls.get());
        var failure = assertThrows(DomainRuleViolationException.class,
                () -> machine.fire("open", "ship", new Request(true, true)));
        assertEquals("order.held", failure.problemCode().orElseThrow());
        assertEquals(1, calls.get());
        assertEquals("sent", machine.fire("open", "ship", VALID));
        assertEquals(2, calls.get());
    }

    @Test
    void queryAndExecutionShareRulesWithoutRememberingCurrentState() {
        var machine = StateMachineBuilder.<String, String, Request>builder()
                .from("open").on("ship").when(PAID.and(HELD.not())).to("sent")
                .from("open").on("edit").to("open")
                .from("open").on("cancel").to("closed").build();
        assertEquals(List.of("ship", "edit", "cancel"), List.copyOf(machine.availableEvents("open", VALID)));
        var blocked = new Request(true, true);
        assertFalse(machine.canFire("open", "ship", blocked));
        assertEquals(Set.of("edit", "cancel"), machine.availableEvents("open", blocked));
        assertEquals("open", machine.fire("open", "edit", blocked));
        assertTrue(machine.availableEvents("sent", VALID).isEmpty());
        assertFalse(machine.canFire("sent", "ship", VALID));
        assertThrows(DomainStateException.class, () -> machine.fire("sent", "ship", VALID));
        assertThrows(DomainRuleViolationException.class, () -> machine.fire("open", "ship", blocked));
    }

    @Test
    void duplicateKeysAreRejectedEvenWithDifferentConditions() {
        assertThrows(IllegalArgumentException.class, () -> StateMachineBuilder.<String, String, Request>builder()
                .from("open").on("ship").when(PAID).to("sent")
                .from("open").on("ship").when(PAID.not()).to("held").build());
        assertThrows(IllegalArgumentException.class, () -> StateMachineBuilder.<String, String, Request>builder()
                .from("open").on("ship").when(" ", PAID).to("sent").build());
    }

    @Test
    void graphSnapshotIsImmutableAndReachabilityIgnoresGuardsAndCycles() {
        var builder = StateMachineBuilder.<Integer, String, Request>builder()
                .from(1).on("next").when(PAID).to(2)
                .from(2).on("back").to(1)
                .from(3).on("finish").to(4);
        var machine = builder.build();
        builder.from(2).on("bridge").to(3);
        assertEquals(3, machine.transitions().size());
        assertEquals(Set.of(1, 2), machine.reachableFrom(1));
        assertEquals(Set.of(1, 2, 3, 4), builder.build().reachableFrom(1));
        assertThrows(UnsupportedOperationException.class, () -> machine.transitions().clear());
        assertThrows(UnsupportedOperationException.class, () -> machine.transitions().getFirst().conditions().clear());
        assertThrows(UnsupportedOperationException.class, () -> machine.availableEvents(1, VALID).clear());
    }
}
