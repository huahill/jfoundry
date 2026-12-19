package io.huahill.jfoundry.application.workflow;

import io.huahill.jfoundry.domain.workflow.ContextCodec;
import io.huahill.jfoundry.domain.workflow.WorkflowContext;

import java.util.Optional;

/// Access is scoped to the attempt. Business code cannot change the lease or task state.
public interface TaskContext {
    String workflowId();
    int round();
    String taskId();
    String stageId();
    String attemptId();
    WorkflowContext context();
    <T> T input(ContextCodec<T> codec);
    Optional<String> checkpoint();
    Optional<String> externalSystem();
    Optional<String> externalReference();
    void saveCheckpoint(String encoded);
    void requireCurrent();

    default <T> void saveCheckpoint(T value, ContextCodec<T> codec) {
        saveCheckpoint(codec.encode(value));
    }

    default <T> Optional<T> checkpoint(ContextCodec<T> codec) {
        return checkpoint().map(codec::decode);
    }
}
