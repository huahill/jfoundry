package io.huahill.jfoundry.domain.workflow;

import io.huahill.jfoundry.domain.statemachine.StateMachine;
import io.huahill.jfoundry.domain.statemachine.StateMachineBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static io.huahill.jfoundry.domain.workflow.WorkflowStatus.*;

/// Workflow aggregate. Decisions depend on task snapshots, never on live task objects.
public record Workflow(String id, WorkflowDefinition definition, WorkflowStatus status,
                       Map<String, Stage> stages, WorkflowContext context, int round) {
    private enum Action { START, COMPLETE, FAIL, WITHDRAW, ABANDON, RESUME, END_CANCELLED_WAIT }

    private static final StateMachine<WorkflowStatus, Action, StageStatus> LIFECYCLE =
            StateMachineBuilder.<WorkflowStatus, Action, StageStatus>builder()
                    .from(WAITING).on(Action.START).to(RUNNING)
                    .from(WAITING).on(Action.WITHDRAW).to(CANCELLED)
                    .from(RUNNING).on(Action.COMPLETE).when(Stage.COMPLETE).to(SUCCEEDED)
                    .from(RUNNING).on(Action.FAIL).when(StageStatus.FAILED::equals).to(FAILED)
                    .from(RUNNING).on(Action.END_CANCELLED_WAIT).when(StageStatus.CANCELLED::equals).to(CANCELLED)
                    .from(FAILED).on(Action.ABANDON).to(CANCELLED)
                    .from(FAILED).on(Action.RESUME).to(RUNNING)
                    .build();

    public Workflow {
        requireKey(id);
        Objects.requireNonNull(definition);
        Objects.requireNonNull(status);
        stages = Map.copyOf(stages);
        Objects.requireNonNull(context);
        if (round < 1) throw new IllegalArgumentException("Invalid round");
    }

    public static Workflow submit(String id, WorkflowDefinition definition) {
        return submit(id, definition, WorkflowContext.empty());
    }

    public static Workflow submit(String id, WorkflowDefinition definition, WorkflowContext initial) {
        var stages = new LinkedHashMap<String, Stage>();
        initialize(definition.root(), stages);
        return new Workflow(id, definition, WAITING, stages, initial, 1);
    }

    private static void initialize(Group group, Map<String, Stage> stages) {
        stages.put(group.key(), new Stage(group.key(), StageStatus.WAITING, 0));
        for (var node : group.children()) if (node instanceof Group child) initialize(child, stages);
    }

    public static Workflow start(String id, WorkflowDefinition definition) { return submit(id, definition).begin(); }
    public Workflow begin() { return change(Action.START); }
    public Workflow withdraw() { return change(Action.WITHDRAW); }
    public Workflow abandon() { return change(Action.ABANDON); }
    public Workflow resume() { return change(Action.RESUME); }

    private Workflow change(Action action) {
        var next = LIFECYCLE.fire(status, action, stages.get(definition.root().key()).status());
        var updated = new LinkedHashMap<>(stages);
        if (action == Action.RESUME) {
            updated.replaceAll((id, stage) -> switch (stage.status()) {
                case FAILED, CANCELLED -> stage.advance(StageStatus.WAITING);
                default -> stage;
            });
        } else if (action == Action.WITHDRAW) {
            updated.replaceAll((id, stage) -> stage.advance(StageStatus.CANCELLED));
        }
        return new Workflow(id, definition, next, updated, context, action == Action.RESUME ? round + 1 : round);
    }

    public record Decision(WorkflowStatus status, Map<String, StageStatus> stages,
                           List<String> ready, List<String> blocked) {
        public Decision {
            stages = Map.copyOf(stages);
            ready = List.copyOf(ready);
            blocked = List.copyOf(blocked);
        }
    }

    public Decision evaluate(Map<String, TaskStatus> tasks) {
        if (status != RUNNING) throw new IllegalStateException("Workflow is not running");
        var tree = new Evaluation(Map.copyOf(tasks));
        var root = tree.visit(definition.root());
        var next = switch (root) {
            case FAILED -> LIFECYCLE.fire(status, Action.FAIL, root);
            case CANCELLED -> LIFECYCLE.fire(status, Action.END_CANCELLED_WAIT, root);
            case SUCCEEDED, SKIPPED -> LIFECYCLE.fire(status, Action.COMPLETE, root);
            case WAITING, RUNNING -> RUNNING;
        };
        return new Decision(next, tree.stages, tree.ready, tree.blocked);
    }

    public Workflow advance(Map<String, TaskStatus> tasks, WorkflowContext outputs) {
        var decision = evaluate(tasks);
        if (!decision.blocked.isEmpty()) throw new IllegalStateException("Settle blocked tasks before advancing");
        var updated = new LinkedHashMap<>(stages);
        updated.replaceAll((key, stage) -> stage.advance(decision.stages.get(key)));
        return new Workflow(id, definition, decision.status, updated, context.merge(outputs.encoded()), round);
    }

    private static final class Evaluation {
        final Map<String, TaskStatus> tasks;
        final Map<String, StageStatus> stages = new LinkedHashMap<>();
        final List<String> ready = new ArrayList<>();
        final List<String> blocked = new ArrayList<>();

        Evaluation(Map<String, TaskStatus> tasks) { this.tasks = tasks; }

        StageStatus visit(Node node) {
            if (node instanceof Step step) {
                var state = Objects.requireNonNull(tasks.get(step.key()), step.key());
                if (state.pending()) ready.add(step.key());
                return Stage.stateOf(state);
            }
            var group = (Group) node;
            int from = ready.size();
            var states = new ArrayList<StageStatus>();
            boolean barrier = false;
            for (var child : group.children()) {
                int first = ready.size();
                var state = visit(child);
                states.add(state);
                if (barrier) ready.subList(first, ready.size()).clear();
                if (group.mode() == Mode.SEQUENCE && (state == StageStatus.WAITING || state == StageStatus.RUNNING)) {
                    barrier = true;
                }
            }
            boolean stop = states.contains(StageStatus.CANCELLED)
                    || group.policy() == FailurePolicy.FAIL_FAST && states.contains(StageStatus.FAILED);
            if (stop) {
                ready.subList(from, ready.size()).clear();
                steps(group).map(Step::key).filter(key -> tasks.get(key).pending())
                        .filter(key -> !blocked.contains(key)).forEach(blocked::add);
            }
            var state = Stage.summarize(states);
            stages.put(group.key(), state);
            return state;
        }
    }
}
