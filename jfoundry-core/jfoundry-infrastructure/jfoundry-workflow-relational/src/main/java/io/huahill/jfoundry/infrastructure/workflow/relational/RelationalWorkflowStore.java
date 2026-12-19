package io.huahill.jfoundry.infrastructure.workflow.relational;

import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/// Shared row mapping for transaction-bound JPA and MyBatis sessions. The caller owns the transaction.
public abstract class RelationalWorkflowStore implements WorkflowStore {
    private final String prefix;

    protected RelationalWorkflowStore(String prefix) {
        if (!prefix.matches("(?:[A-Za-z_][A-Za-z_0-9]{0,29})?")) {
            throw new IllegalArgumentException("Invalid workflow table prefix");
        }
        this.prefix = prefix;
    }

    protected abstract <T> T connected(Function<Connection, T> action);

    @FunctionalInterface
    private interface Operation<T> { T apply(Statements sql) throws SQLException; }

    private <T> T execute(boolean write, Operation<T> action) {
        return connected(connection -> {
            try {
                if (write && connection.getAutoCommit()) throw new IllegalStateException("Workflow transaction required");
                return action.apply(new Statements(connection, prefix));
            } catch (SQLException failure) {
                throw new IllegalStateException("Workflow persistence failed", failure);
            }
        });
    }

    @Override
    public Optional<WorkflowSnapshot> find(String id) {
        return execute(false, sql -> new WorkflowReader(sql).read(id, false));
    }

    @Override
    public Optional<WorkflowSnapshot> lock(String id) {
        return execute(true, sql -> new WorkflowReader(sql).read(id, true));
    }

    @Override
    public List<String> candidates(Instant now, String after, int limit) {
        if (limit <= 0) throw new IllegalArgumentException("Invalid page size");
        return execute(false, sql -> sql.query("""
                SELECT w.id FROM #workflow w
                 WHERE w.id > ? AND w.workflow_status IN (?, ?)
                   AND EXISTS (SELECT 1 FROM #workflow_stage s JOIN #workflow_task t ON t.stage_id = s.id
                                WHERE s.workflow_id = w.id AND (t.task_status = 'WAITING'
                                    OR t.lease_until <= ? OR t.timeout_at <= ?))
                 ORDER BY w.id LIMIT ?
                """, row -> row.getString(1), after, WorkflowStatus.WAITING, WorkflowStatus.RUNNING, now, now, limit));
    }

    @Override
    public void insert(WorkflowSnapshot snapshot) {
        execute(true, sql -> { new WorkflowWriter(sql).insert(snapshot); return true; });
    }

    @Override
    public void update(WorkflowSnapshot snapshot) {
        execute(true, sql -> { new WorkflowWriter(sql).update(snapshot); return true; });
    }
}
