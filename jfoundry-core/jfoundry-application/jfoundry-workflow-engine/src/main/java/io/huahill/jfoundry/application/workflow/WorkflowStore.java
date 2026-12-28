package io.huahill.jfoundry.application.workflow;

import java.time.Instant;
import java.util.List;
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
}
