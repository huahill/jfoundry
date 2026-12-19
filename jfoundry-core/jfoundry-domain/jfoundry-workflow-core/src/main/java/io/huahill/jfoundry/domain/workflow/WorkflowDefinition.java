package io.huahill.jfoundry.domain.workflow;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/// A finite, materialized plan. Only stable codes and encoded values cross the persistence boundary.
public record WorkflowDefinition(String code, Group root, int maxParallelism) {
    public WorkflowDefinition {
        requireKey(code);
        if (maxParallelism < 1) throw new IllegalArgumentException("Invalid parallelism");
        validate(root, new HashSet<>());
    }

    public enum Mode { SEQUENCE, PARALLEL }
    public enum FailurePolicy { FAIL_FAST, CONTINUE }
    public enum TaskTransactionMode { LOCAL, INDEPENDENT }
    public enum ReplayPolicy { FORBID_REPLAY, ALLOW_REPLAY }

    public sealed interface Node permits Group, Step {
        String key();
        String condition();
    }

    public record Group(String key, Mode mode, FailurePolicy policy, String condition,
                        List<Node> children) implements Node {
        public Group {
            requireKey(key);
            Objects.requireNonNull(mode);
            Objects.requireNonNull(policy);
            Objects.requireNonNull(condition);
            children = List.copyOf(children);
            if (children.isEmpty() || children.stream().anyMatch(Group.class::isInstance)
                    && children.stream().anyMatch(Step.class::isInstance)) {
                throw new IllegalArgumentException("A stage requires either tasks or child stages: " + key);
            }
        }

        public Group onFailure(FailurePolicy value) { return new Group(key, mode, value, condition, children); }
        public Group when(String code) { return new Group(key, mode, policy, requireKey(code), children); }
    }

    public record Step(String key, String handler, String condition, String input, TaskPolicy policy) implements Node {
        public Step {
            requireKey(key);
            requireKey(handler);
            Objects.requireNonNull(condition);
            Objects.requireNonNull(input);
            Objects.requireNonNull(policy);
        }

        public Step when(String code) { return new Step(key, handler, requireKey(code), input, policy); }
        public Step withPolicy(TaskPolicy value) { return new Step(key, handler, condition, input, value); }

        public <T> Step input(T value, ContextCodec<T> codec) {
            return new Step(key, handler, condition, codec.encode(value), policy);
        }
    }

    /// Zero execution timeout disables that deadline. The lease still applies.
    public record TaskPolicy(TaskTransactionMode transactionMode, ReplayPolicy replay, int maxAttempts,
                             Duration backoff, boolean exponential, Duration executionTimeout) {
        public TaskPolicy {
            Objects.requireNonNull(transactionMode);
            Objects.requireNonNull(replay);
            if (maxAttempts < 1 || backoff.isNegative() || executionTimeout.isNegative()) {
                throw new IllegalArgumentException("Invalid retry or timeout policy");
            }
        }

        public static TaskPolicy defaults() {
            return new TaskPolicy(TaskTransactionMode.INDEPENDENT, ReplayPolicy.FORBID_REPLAY,
                    1, Duration.ZERO, false, Duration.ZERO);
        }

        public Duration delay(int failedAttempt) {
            if (failedAttempt < 1) throw new IllegalArgumentException("Invalid attempt");
            return exponential ? backoff.multipliedBy(1L << Math.min(30, failedAttempt - 1)) : backoff;
        }
    }

    public static Group sequence(String key, Node... children) {
        return new Group(key, Mode.SEQUENCE, FailurePolicy.FAIL_FAST, "", List.of(children));
    }

    public static Group parallel(String key, Node... children) {
        return new Group(key, Mode.PARALLEL, FailurePolicy.FAIL_FAST, "", List.of(children));
    }

    public static Step task(String key, String handler) {
        return new Step(key, handler, "", "", TaskPolicy.defaults());
    }

    public List<Step> tasks() { return steps(root).toList(); }

    static Stream<Step> steps(Node node) {
        return switch (node) {
            case Step step -> Stream.of(step);
            case Group stage -> stage.children.stream().flatMap(WorkflowDefinition::steps);
        };
    }

    private static void validate(Node node, Set<String> keys) {
        if (!keys.add(node.key())) throw new IllegalArgumentException("Duplicate node " + node.key());
        if (node instanceof Group group) group.children.forEach(child -> validate(child, keys));
    }

    static String requireKey(String key) {
        if (key.isBlank()) throw new IllegalArgumentException("Empty key");
        return key;
    }
}
