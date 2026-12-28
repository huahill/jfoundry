package io.huahill.jfoundry.domain.workflow;

import io.huahill.jfoundry.domain.identifier.UuidV7;

import io.huahill.jfoundry.domain.specification.Requirement;
import io.huahill.jfoundry.domain.statemachine.StateMachine;
import io.huahill.jfoundry.domain.statemachine.StateMachineBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import static io.huahill.jfoundry.domain.workflow.TaskStatus.*;
import static io.huahill.jfoundry.domain.workflow.OutcomeCertainty.*;
import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;

/// The task owns its attempts. Callers persist each returned revision using a version check.
public record Task(String id, Step step, TaskStatus status, int attemptsInRound, List<TaskAttempt> attempts,
                   Instant leaseUntil, Instant deadline, String checkpoint, String system, String reference,
                   Optional<CancellationReason> cancellation) {
    private static final StateMachine<TaskStatus, TaskStatus, Task> STATES = states();

    private static StateMachine<TaskStatus, TaskStatus, Task> states() {
        var builder = StateMachineBuilder.<TaskStatus, TaskStatus, Task>builder();
        for (var source : List.of(WAITING, RETRY_WAIT)) {
            builder.from(source).on(RUNNING).to(RUNNING).from(source).on(CANCELLED).to(CANCELLED);
        }
        builder.from(WAITING).on(SKIPPED).to(SKIPPED)
                .from(RUNNING).on(WAITING_ASYNC).to(WAITING_ASYNC)
                .from(WAITING_ASYNC).on(CANCELLED).to(CANCELLED)
                .from(CANCELLED).on(WAITING).when(t -> t.cancellation.equals(Optional.of(CancellationReason.FAIL_FAST)))
                .to(WAITING);
        for (var source : List.of(RUNNING, WAITING_ASYNC)) {
            for (var target : List.of(SUCCEEDED, FAILED, TIMED_OUT, RETRY_WAIT)) {
                builder.from(source).on(target).to(target);
            }
        }
        for (var source : List.of(FAILED, TIMED_OUT)) {
            for (var target : List.of(WAITING, SUCCEEDED, WAITING_ASYNC)) {
                builder.from(source).on(target).to(target);
            }
        }
        return builder.build();
    }

    public Task {
        requireKey(id);
        Objects.requireNonNull(step);
        Objects.requireNonNull(status);
        attempts = List.copyOf(attempts);
        Objects.requireNonNull(leaseUntil);
        Objects.requireNonNull(deadline);
        Objects.requireNonNull(checkpoint);
        Objects.requireNonNull(system);
        Objects.requireNonNull(reference);
        Objects.requireNonNull(cancellation);
        if (attemptsInRound < 0 || attemptsInRound > attempts.size()
                || status.active() && attempts.isEmpty() || cancellation.isPresent() != (status == CANCELLED)) {
            throw new IllegalArgumentException("Inconsistent task snapshot");
        }
    }

    public static Task create(String id, Step step) {
        return new Task(id, step, WAITING, 0, List.of(), Instant.MAX, Instant.MAX, "", "", "", Optional.empty());
    }

    public TaskAttempt latest() { return attempts.getLast(); }

    public boolean due(Instant now) {
        return switch (status) {
            case WAITING -> true;
            case RUNNING -> !now.isBefore(leaseUntil) || !now.isBefore(deadline);
            case WAITING_ASYNC, RETRY_WAIT -> !now.isBefore(deadline);
            default -> false;
        };
    }

    private TaskStatus transition(TaskStatus target) {
        if (!STATES.canFire(status, target, this)) throw new IllegalStateException("Illegal task transition");
        return STATES.fire(status, target, this);
    }

    public Task claim(String attemptId, String worker, Instant now, Duration lease) {
        if (!status.pending() || !due(now) || attempts.stream().anyMatch(a -> a.id().equals(attemptId))) {
            throw new IllegalStateException("Attempt is not eligible");
        }
        var history = new ArrayList<>(attempts);
        history.add(new TaskAttempt(attemptId, worker, now, Instant.MAX, RUNNING, UNKNOWN, ""));
        return new Task(id, step, transition(RUNNING), attemptsInRound + 1, history,
                leaseEnd(now, lease), end(now, step.policy().executionTimeout()), checkpoint,
                system, reference, Optional.empty());
    }

    private static Instant leaseEnd(Instant now, Duration lease) {
        if (!lease.isPositive()) throw new IllegalArgumentException("Lease must be positive");
        return now.plus(lease);
    }

    private static Instant end(Instant now, Duration timeout) {
        if (timeout.isNegative()) throw new IllegalArgumentException("Negative timeout");
        return timeout.isZero() ? Instant.MAX : now.plus(timeout);
    }

    public void requireCurrent(String attemptId, String worker, Instant now) {
        List<Requirement<Task>> checks = List.of(
                Requirement.of("NOT_RUNNING", task -> task.status == RUNNING),
                Requirement.of("STALE_ATTEMPT", task -> task.latest().id().equals(attemptId)),
                Requirement.of("NOT_OWNER", task -> task.latest().worker().equals(worker)),
                Requirement.of("EXPIRED", task -> !task.due(now)));
        Requirement.firstRejection(this, checks).ifPresent(code -> { throw new IllegalStateException(code); });
    }

    public Task checkpoint(String attemptId, String worker, Instant now, String value) {
        requireCurrent(attemptId, worker, now);
        return new Task(id, step, status, attemptsInRound, attempts, leaseUntil, deadline, value,
                system, reference, cancellation);
    }

    public Task renew(String attemptId, String worker, Instant now, Duration lease) {
        requireCurrent(attemptId, worker, now);
        return new Task(id, step, status, attemptsInRound, attempts, leaseEnd(now, lease), deadline,
                checkpoint, system, reference, cancellation);
    }

    public Task succeed(String attemptId, String worker, Instant now) {
        requireCurrent(attemptId, worker, now);
        return result(SUCCEEDED, now, CONFIRMED, "", false);
    }

    public Task fail(String attemptId, String worker, Instant now, String detail,
                     boolean retryable, OutcomeCertainty certainty) {
        requireCurrent(attemptId, worker, now);
        return result(FAILED, now, certainty, detail, retryable);
    }

    public Task await(String attemptId, String worker, Instant now, String externalSystem,
                      String externalReference, Duration timeout) {
        requireCurrent(attemptId, worker, now);
        var history = updated(latest().finish(now, WAITING_ASYNC, UNKNOWN, ""));
        return new Task(id, step, transition(WAITING_ASYNC), attemptsInRound, history, Instant.MAX,
                end(now, timeout), checkpoint, requireKey(externalSystem), requireKey(externalReference), Optional.empty());
    }

    public Task expire(Instant now) {
        if (!status.active() || !due(now)) throw new IllegalStateException("Not expired");
        boolean timeout = !now.isBefore(deadline);
        return result(timeout ? TIMED_OUT : FAILED, now, UNKNOWN, timeout ? "TIMED_OUT" : "LEASE_EXPIRED", true);
    }

    public Task reviseWait(String token, Instant now, String target, Instant until) {
        if (status != WAITING_ASYNC || !latest().id().equals(token) || due(now) || !until.isAfter(now)) {
            throw new IllegalStateException("Invalid wait revision");
        }
        return new Task(id, step, status, attemptsInRound, attempts, leaseUntil, until, checkpoint,
                system, requireKey(target), cancellation);
    }

    public Task signal(String token, TaskStatus outcome, Instant now, String detail) {
        if (status != WAITING_ASYNC || !latest().id().equals(token) || due(now)
                || outcome != SUCCEEDED && outcome != FAILED && outcome != CANCELLED) {
            throw new IllegalStateException("Invalid signal");
        }
        return result(outcome, now, CONFIRMED, detail, false);
    }

    private Task result(TaskStatus outcome, Instant now, OutcomeCertainty certainty,
                        String reason, boolean retryable) {
        var policy = step.policy();
        boolean retry = retryable && attemptsInRound < policy.maxAttempts()
                && (certainty == CONFIRMED || policy.replay() == ReplayPolicy.ALLOW_REPLAY);
        return new Task(id, step, transition(retry ? RETRY_WAIT : outcome), attemptsInRound,
                updated(latest().finish(now, outcome, certainty, reason)), Instant.MAX,
                retry ? now.plus(policy.delay(attemptsInRound)) : Instant.MAX, checkpoint, system, reference,
                outcome == CANCELLED ? Optional.of(CancellationReason.WORKFLOW_CANCELLED) : Optional.empty());
    }

    private List<TaskAttempt> updated(TaskAttempt last) {
        var history = new ArrayList<>(attempts);
        history.set(history.size() - 1, last);
        return history;
    }

    public Task skip() {
        return new Task(id, step, transition(SKIPPED), attemptsInRound, attempts,
                Instant.MAX, Instant.MAX, checkpoint, system, reference, Optional.empty());
    }

    public Task cancel(CancellationReason reason) {
        if (!status.pending()) throw new IllegalStateException("Active tasks cannot be cancelled directly");
        return new Task(id, step, transition(CANCELLED), attemptsInRound, attempts,
                Instant.MAX, Instant.MAX, checkpoint, system, reference, Optional.of(reason));
    }

    public Task recover(Recovery evidence, Instant now) {
        if (status == CANCELLED) {
            if (evidence != Recovery.RETRY) throw new IllegalStateException("Not a failure");
        } else if (!status.failed() || evidence == Recovery.RETRY && latest().certainty() == UNKNOWN) {
            throw new IllegalStateException("Recovery requires verified evidence");
        }
        var target = switch (evidence) {
            case RETRY, CONFIRMED_NOT_EXECUTED -> WAITING;
            case CONFIRMED_COMPLETED -> SUCCEEDED;
            case STILL_RUNNING -> WAITING_ASYNC;
        };
        var history = attempts;
        if (target == WAITING_ASYNC) {
            if (reference.isEmpty()) throw new IllegalStateException("An external reference is required");
            var next = new ArrayList<>(attempts);
            next.add(new TaskAttempt(UuidV7.generateString(), latest().worker(), now,
                    Instant.MAX, WAITING_ASYNC, UNKNOWN, "REATTACHED"));
            history = next;
        }
        return new Task(id, step, transition(target), 0, history, Instant.MAX, Instant.MAX,
                checkpoint, system, reference, Optional.empty());
    }
}
