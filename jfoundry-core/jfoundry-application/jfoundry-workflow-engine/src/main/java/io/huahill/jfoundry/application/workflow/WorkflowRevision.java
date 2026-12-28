package io.huahill.jfoundry.application.workflow;

import org.jmolecules.event.types.DomainEvent;

import io.huahill.jfoundry.domain.identifier.UuidV7;
import io.huahill.jfoundry.domain.workflow.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;

/// One transaction's changes to a locked workflow and the tasks it references.
final class WorkflowRevision {
    Workflow workflow;
    final long version;
    final Map<String, Task> tasks;
    final Map<String, Boolean> conditions;
    private final WorkflowSnapshot previousSnapshot;
    private final List<WorkflowEvent> history;
    private final int previousSize;
    private final Map<String, Task> previousTasks;

    WorkflowRevision(WorkflowSnapshot snapshot) {
        previousSnapshot = snapshot;
        workflow = snapshot.workflow();
        version = snapshot.version();
        previousTasks = snapshot.tasks();
        tasks = new LinkedHashMap<>(previousTasks);
        conditions = new LinkedHashMap<>(snapshot.conditions());
        history = new ArrayList<>(snapshot.events());
        previousSize = history.size();
    }

    WorkflowSnapshot previous() {
        return previousSnapshot;
    }

    static WorkflowSnapshot create(Workflow workflow, Instant now) {
        var tasks = workflow.definition().tasks().stream().collect(Collectors.toMap(
                Step::key, step -> Task.create(UuidV7.generateString(), step)));
        var created = new WorkflowEvent(workflow.id(), 1, WorkflowEvent.Kind.CREATED, now, 1);
        return new WorkflowSnapshot(workflow, 0, tasks, Map.of(), List.of(created));
    }

    WorkflowSnapshot snapshot() {
        return new WorkflowSnapshot(workflow, version + 1, tasks, conditions, history);
    }

    void event(WorkflowEvent.Kind kind, Instant now) {
        history.add(new WorkflowEvent(workflow.id(), history.size() + 1L, kind, now, workflow.round()));
    }

    List<? extends DomainEvent> changes(Instant now) {
        if (history.size() != previousSize) return List.copyOf(history.subList(previousSize, history.size()));
        for (var entry : tasks.entrySet()) {
            var before = previousTasks.get(entry.getKey());
            var task = entry.getValue();
            if (task.status() != before.status() || !task.reference().equals(before.reference())) {
                return List.of(new WorkflowProgress(workflow.id(), now));
            }
        }
        return List.of();
    }

    void start(Instant now) {
        if (workflow.status() == WorkflowStatus.WAITING) {
            workflow = workflow.begin();
            event(WorkflowEvent.Kind.STARTED, now);
        }
    }

    Map<String, TaskStatus> statuses() {
        var result = new LinkedHashMap<String, TaskStatus>();
        tasks.forEach((key, task) -> result.put(key, task.status()));
        return result;
    }

    void advance(WorkflowContext outputs, Instant now) {
        var decision = workflow.evaluate(statuses());
        var reason = tasks.values().stream().anyMatch(t ->
                t.cancellation().filter(CancellationReason.WORKFLOW_CANCELLED::equals).isPresent())
                ? CancellationReason.WORKFLOW_CANCELLED : CancellationReason.FAIL_FAST;
        for (var key : decision.blocked()) tasks.computeIfPresent(key, (k, t) -> t.cancel(reason));
        workflow = workflow.advance(statuses(), outputs);
        switch (workflow.status()) {
            case SUCCEEDED -> event(WorkflowEvent.Kind.SUCCEEDED, now);
            case FAILED -> event(WorkflowEvent.Kind.FAILED, now);
            case CANCELLED -> event(WorkflowEvent.Kind.CANCELLED, now);
            default -> { }
        }
    }

    void resume(Map<String, Recovery> decisions, Instant now) {
        workflow = workflow.resume();
        for (var key : decisions.keySet()) {
            var task = tasks.get(key);
            if (task == null || !task.status().failed()) throw new IllegalArgumentException("Not failed: " + key);
        }
        tasks.replaceAll((key, task) -> {
            if (task.status().failed()) return task.recover(decisions.getOrDefault(key, Recovery.RETRY), now);
            if (task.cancellation().filter(CancellationReason.FAIL_FAST::equals).isPresent()) {
                return task.recover(Recovery.RETRY, now);
            }
            return task;
        });
        event(WorkflowEvent.Kind.RESUMED, now);
        advance(WorkflowContext.empty(), now);
    }

    static List<Node> path(Group root, String key) {
        var result = new ArrayList<Node>();
        if (!find(root, key, result)) throw new IllegalArgumentException("Unknown task " + key);
        return result;
    }

    private static boolean find(Node node, String key, List<Node> path) {
        path.add(node);
        if (node instanceof Step step && step.key().equals(key)) return true;
        if (node instanceof Group group) {
            for (var child : group.children()) if (find(child, key, path)) return true;
        }
        path.removeLast();
        return false;
    }

    boolean matches(List<Node> path, Handlers handlers) {
        for (var node : path) {
            if (!node.condition().isEmpty() && !conditions.computeIfAbsent(node.key(),
                    k -> handlers.test(node, workflow.context()))) {
                skip(node);
                return false;
            }
        }
        return true;
    }

    private void skip(Node node) {
        switch (node) {
            case Step step -> tasks.computeIfPresent(step.key(), (key, task) -> task.skip());
            case Group group -> group.children().forEach(this::skip);
        }
    }
}
