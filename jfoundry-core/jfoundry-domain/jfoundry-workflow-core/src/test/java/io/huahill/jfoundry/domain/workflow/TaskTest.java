package io.huahill.jfoundry.domain.workflow;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static io.huahill.jfoundry.domain.workflow.TaskStatus.*;
import static io.huahill.jfoundry.domain.workflow.OutcomeCertainty.*;
import static org.junit.jupiter.api.Assertions.*;

class TaskTest {
    private static final Instant NOW = Instant.parse("2026-12-19T11:00:00Z");
    private static final Duration LEASE = Duration.ofSeconds(10);
    private final Task initial = Task.create("id", task("sql", "init"));
    private final Task running = initial.claim("a", "pod", NOW, LEASE);

    @Test
    void expiredAttemptCannotWriteEvenIfTheSamePodClaimsAgain() {
        var saved = running.checkpoint("a", "pod", NOW, "marker");
        var expired = saved.expire(NOW.plus(LEASE));
        assertEquals(FAILED, expired.status());
        assertEquals(UNKNOWN, expired.latest().certainty());
        assertThrows(IllegalStateException.class, () -> expired.recover(Recovery.RETRY, NOW));
        var resumed = expired.recover(Recovery.CONFIRMED_NOT_EXECUTED, NOW.plus(LEASE));
        var next = resumed.claim("b", "pod", NOW.plus(LEASE), LEASE);
        assertEquals("marker", next.checkpoint());
        assertEquals(2, next.attempts().size());
        assertEquals(1, next.attemptsInRound());
        assertThrows(IllegalStateException.class, () -> next.checkpoint("a","pod",NOW.plus(LEASE),"stale"));
        assertThrows(IllegalStateException.class, () -> next.succeed("b","pod",NOW.plusSeconds(20)));
    }

    @Test
    void signalsCannotSettleANewerWaitAndInfiniteWaitHasNoExpiry() {
        var waiting = running.await("a", "pod", NOW, "mks", "123", Duration.ZERO);
        assertEquals(WAITING_ASYNC, waiting.status());
        assertFalse(waiting.due(NOW.plusSeconds(36000)));
        var done = waiting.signal("a", SUCCEEDED, NOW, "ok");
        assertEquals(SUCCEEDED, done.status());
        assertThrows(IllegalStateException.class, () -> waiting.signal("old", SUCCEEDED, NOW, "ok"));
        assertThrows(IllegalStateException.class, () -> done.recover(Recovery.RETRY, NOW));
    }

    @Test
    void confirmedFailureBacksOffAndExecutionDeadlineDoesNotMoveOnHeartbeat() {
        var policy = new TaskPolicy(TaskTransactionMode.INDEPENDENT, ReplayPolicy.FORBID_REPLAY,
                3, Duration.ofSeconds(2), true, Duration.ofSeconds(12));
        var first = Task.create("id", task("sql","init").withPolicy(policy)).claim("a","pod",NOW,LEASE);
        var retry = first.fail("a","pod",NOW,"failure",true,CONFIRMED);
        assertEquals(RETRY_WAIT, retry.status());
        assertFalse(retry.due(NOW.plusSeconds(1)));
        var second = retry.claim("b","pod",NOW.plusSeconds(2),LEASE);
        assertEquals(Duration.ofSeconds(4), policy.delay(2));
        var renewed = second.renew("b","pod",NOW.plusSeconds(10),LEASE);
        assertEquals(TIMED_OUT, renewed.expire(NOW.plusSeconds(14)).status());
    }

    @Test
    void resumeOnlyReopensTasksCancelledByFailure() {
        assertEquals(WAITING, initial.cancel(CancellationReason.FAIL_FAST).recover(Recovery.RETRY, NOW).status());
        assertThrows(IllegalStateException.class, () ->
                initial.cancel(CancellationReason.WORKFLOW_CANCELLED).recover(Recovery.RETRY, NOW));
    }
}
