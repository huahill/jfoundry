package io.huahill.jfoundry.domain.workflow;

import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;

/// Immutable, append-only output shared by tasks of one workflow.
public record WorkflowContext(Map<String, String> encoded) {
    public WorkflowContext {
        encoded = Map.copyOf(encoded);
        if (encoded.keySet().stream().anyMatch(String::isBlank)) throw new IllegalArgumentException("Blank key");
    }

    public static WorkflowContext empty() { return new WorkflowContext(Map.of()); }
    public static WorkflowContext restore(Map<String, String> encoded) { return new WorkflowContext(encoded); }

    public <T> T require(ContextKey<T> key) {
        var value = encoded.get(key.name());
        if (value == null) throw new NoSuchElementException(key.name());
        return key.codec().decode(value);
    }

    public <T> WorkflowContext with(ContextKey<T> key, T value) {
        return merge(Map.of(key.name(), key.codec().encode(value)));
    }

    public WorkflowContext merge(Map<String, String> outputs) {
        var combined = new HashMap<>(encoded);
        outputs.forEach((name, value) -> {
            var current = combined.putIfAbsent(name, value);
            if (current != null && !current.equals(value)) {
                throw new IllegalStateException("Conflicting workflow output: " + name);
            }
        });
        return new WorkflowContext(combined);
    }
}
