package io.huahill.jfoundry.application.workflow;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/// A transaction-bound store. Lock the root before reading task rows. An update must compare
/// against version - 1 and atomically persist the new root, children, attempts and event delta.
public interface WorkflowStore {
    Optional<WorkflowSnapshot> find(String id);
    Optional<WorkflowSnapshot> lock(String id);
    List<String> candidates(Instant now, String after, int limit);
    void insert(WorkflowSnapshot snapshot);
    void update(WorkflowSnapshot snapshot);
}
