package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.domain.workflow.WorkflowContext;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition.Group;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition.Node;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition.Step;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/// Registration uses stable codes. A rolling deployment can skip tasks it cannot handle.
public final class Handlers {
    private final Map<String, TaskHandler> tasks = new ConcurrentHashMap<>();
    private final Map<String, Predicate<WorkflowContext>> conditions = new ConcurrentHashMap<>();

    public void register(String code, TaskHandler handler) {
        if (code.isBlank() || tasks.putIfAbsent(code, handler) != null) {
            throw new IllegalArgumentException("Invalid or duplicate handler: " + code);
        }
    }

    public void condition(String code, Predicate<WorkflowContext> predicate) {
        if (code.isBlank() || conditions.putIfAbsent(code, predicate) != null) {
            throw new IllegalArgumentException("Invalid or duplicate condition: " + code);
        }
    }

    public Optional<TaskHandler> find(String code) { return Optional.ofNullable(tasks.get(code)); }

    void validate(WorkflowDefinition definition) { validate(definition.root()); }

    private void validate(Node node) {
        if (!supports(node)) throw new IllegalArgumentException("Unregistered handler or condition: " + node.key());
        if (node instanceof Group group) group.children().forEach(this::validate);
    }

    boolean supports(Node node) {
        return (node.condition().isEmpty() || conditions.containsKey(node.condition()))
                && (!(node instanceof Step step) || tasks.containsKey(step.handler()));
    }

    boolean test(Node node, WorkflowContext context) {
        return node.condition().isEmpty() || conditions.get(node.condition()).test(context);
    }
}
