package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.domain.workflow.Task;
import io.huahill.jfoundry.domain.workflow.Workflow;

import java.util.List;
import java.util.Map;

/// Consistent read of independent aggregates at one workflow revision.
public record WorkflowSnapshot(Workflow workflow, long version, Map<String, Task> tasks,
                               Map<String, Boolean> conditions, List<WorkflowEvent> events) {
    public WorkflowSnapshot {
        tasks = Map.copyOf(tasks);
        conditions = Map.copyOf(conditions);
        events = List.copyOf(events);
        if (version < 0 || tasks.size() != workflow.definition().tasks().size()) {
            throw new IllegalArgumentException("Incomplete workflow snapshot");
        }
        for (var step : workflow.definition().tasks()) {
            if (!tasks.containsKey(step.key()) || !tasks.get(step.key()).step().equals(step)) {
                throw new IllegalArgumentException("Task does not match persisted definition: " + step.key());
            }
        }
    }
}
