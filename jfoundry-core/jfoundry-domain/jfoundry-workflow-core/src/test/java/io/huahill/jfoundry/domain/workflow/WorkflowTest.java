package io.huahill.jfoundry.domain.workflow;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkflowTest {
    @Test
    void freezesNestedStagesAndRejectsAmbiguousPlans() {
        var steps = new ArrayList<Node>(List.of(task("a", "create")));
        var root = new Group("root", Mode.SEQUENCE, FailurePolicy.FAIL_FAST, "", steps);
        steps.clear();
        var definition = new WorkflowDefinition("create", root, 2);
        assertEquals(1, definition.tasks().size());
        assertThrows(IllegalArgumentException.class, () -> parallel("empty"));
        assertThrows(IllegalArgumentException.class, () ->
                new WorkflowDefinition("create", sequence("root", root), 1));
        assertThrows(IllegalArgumentException.class, () ->
                sequence("mix", root, task("b", "run")));
    }

    @Test
    void conflictingUpdatesAreAtomicAndTypesSurviveReload() {
        var key = ContextKey.longKey("tenantId");
        var other = ContextKey.stringKey("name");
        var context = WorkflowContext.empty().with(key, 42L);
        assertEquals(42L, WorkflowContext.restore(context.encoded()).require(key));
        assertEquals(context, context.with(key, 42L));
        assertThrows(IllegalStateException.class, () -> context.merge(Map.of("name","A", "tenantId","33")));
        assertFalse(context.encoded().containsKey(other.name()));
        assertThrows(IllegalArgumentException.class, () -> ContextKey.validate(key, ContextKey.stringKey("tenantId")));
    }

    @Test
    void failFastBlocksUnclaimedPeersButLetsOwnedAttemptsSettle() {
        var flow = Workflow.start("1", new WorkflowDefinition("job", parallel("root",
                task("a","job"), task("b","job"), task("c","job")), 2));
        var draining = flow.evaluate(Map.of("a", TaskStatus.FAILED, "b", TaskStatus.RUNNING,
                "c", TaskStatus.WAITING));
        assertEquals(List.of("c"), draining.blocked());
        assertTrue(draining.ready().isEmpty());
        assertEquals(WorkflowStatus.RUNNING, draining.status());
        var failed = flow.evaluate(Map.of("a", TaskStatus.FAILED, "b", TaskStatus.SUCCEEDED,
                "c", TaskStatus.CANCELLED));
        assertEquals(WorkflowStatus.FAILED, failed.status());
    }

    @Test
    void skipsAreNormalAndContinueDoesNotHideFailures() {
        var flow = Workflow.start("1", new WorkflowDefinition("job",
                sequence("root", task("a","job"), task("b","job")).onFailure(FailurePolicy.CONTINUE), 1));
        var next = flow.evaluate(Map.of("a", TaskStatus.FAILED, "b", TaskStatus.WAITING));
        assertEquals(List.of("b"), next.ready());
        assertEquals(WorkflowStatus.FAILED, flow.evaluate(Map.of("a", TaskStatus.FAILED,
                "b", TaskStatus.SUCCEEDED)).status());
        var empty = flow.evaluate(Map.of("a", TaskStatus.SKIPPED, "b", TaskStatus.SKIPPED));
        assertEquals(WorkflowStatus.SUCCEEDED, empty.status());
        assertEquals(StageStatus.SKIPPED, empty.stages().get("root"));
    }

    @Test
    void cancellationDoesNotInterruptAnotherBranchOrStartLaterWork() {
        var plan = new WorkflowDefinition("x", sequence("top",
                parallel("first", task("a","h"), task("b","h")), sequence("later", task("c","h"))), 2);
        var flow = Workflow.start("1", plan);
        var decision = flow.evaluate(Map.of("a", TaskStatus.CANCELLED, "b", TaskStatus.WAITING_ASYNC,
                "c", TaskStatus.WAITING));
        assertTrue(decision.ready().isEmpty());
        assertEquals(WorkflowStatus.RUNNING, decision.status());
        var stopped = flow.evaluate(Map.of("a", TaskStatus.CANCELLED, "b", TaskStatus.SUCCEEDED,
                "c", TaskStatus.WAITING));
        assertEquals(List.of("c"), stopped.blocked());
        assertThrows(RuntimeException.class, flow::withdraw);
    }

    @Test
    void withdrawingBeforeStartCancelsEveryStage() {
        var plan = new WorkflowDefinition("x", sequence("top", task("a","h")), 1);
        var flow = Workflow.submit("id", plan).withdraw();
        assertEquals(WorkflowStatus.CANCELLED, flow.status());
        assertEquals(StageStatus.CANCELLED, flow.stages().get("top").status());
        assertThrows(RuntimeException.class, flow::begin);
    }
}
