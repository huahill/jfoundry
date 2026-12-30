package io.huahill.jfoundry.application.workflow;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/// A transaction-bound store. Lock the root before reading task rows. An update must compare
/// against version - 1 and atomically persist the new root, children, attempts and event delta.
public interface WorkflowStore {
    Optional<WorkflowSnapshot> find(String id);
    Optional<WorkflowSnapshot> lock(String id);

    /// Attempts to lock a workflow without waiting when the underlying store supports skip-locked reads.
    /// Returns empty when the workflow is missing or locked by another worker.
    default Optional<WorkflowSnapshot> tryLock(String id) {
        return lock(id);
    }

    /// Verifies that the claimed task attempt still holds a non-expired running lease.
    default void requireCurrent(String workflowId, String taskKey, String taskId,
                                String attemptId, String worker, Instant now) {
        var task = find(workflowId).orElseThrow().tasks().get(taskKey);
        if (task == null) throw new NoSuchElementException(taskKey);
        task.requireCurrent(attemptId, worker, now);
    }

    List<String> candidates(Instant now, String after, int limit);

    /// Returns active workflows with expired leases or wait deadlines after the given cursor.
    default List<String> expiredCandidates(Instant now, String after, int limit) {
        return candidates(now, after, limit);
    }

    void insert(WorkflowSnapshot snapshot);
    void update(WorkflowSnapshot snapshot);

    /// Updates a workflow from its previously locked snapshot so stores can persist only changed rows.
    default void update(WorkflowSnapshot previous, WorkflowSnapshot next) {
        update(next);
    }

    /// Returns a page of WAITING_ASYNC tasks for the given external system ordered by task identifier.
    default List<WaitingExternalTask> waitingExternalTasks(String externalSystem, String afterTaskId, int limit) {
        throw new UnsupportedOperationException("waitingExternalTasks is not supported by this WorkflowStore");
    }

    /// Looks up external wait routing metadata for one task identifier.
    default Optional<WaitingExternalTask> findExternalTask(String taskId) {
        throw new UnsupportedOperationException("findExternalTask is not supported by this WorkflowStore");
    }

    /// Returns the persisted checkpoint string for one task when present and non-empty.
    default Optional<String> findTaskCheckpoint(String taskId) {
        throw new UnsupportedOperationException("findTaskCheckpoint is not supported by this WorkflowStore");
    }

    /// Returns counts of non-terminal stages and tasks currently open in the workflow store.
    default WorkflowOpenWork openWork() {
        throw new UnsupportedOperationException("openWork is not supported by this WorkflowStore");
    }
}
