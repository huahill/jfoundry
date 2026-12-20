package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/// Shared row mapping for transaction-bound JPA and MyBatis sessions. The caller owns the transaction.
public final class JdbcWorkflowStore implements WorkflowStore {
    private final JdbcConnectionAccess access;
    private final String prefix;

    public JdbcWorkflowStore(JdbcConnectionAccess access, String prefix) {
        this.access = Objects.requireNonNull(access);
        if (!prefix.matches("(?:[A-Za-z_][A-Za-z_0-9]{0,29})?")) {
            throw new IllegalArgumentException("Invalid workflow table prefix");
        }
        this.prefix = prefix;
    }

    @FunctionalInterface
    private interface Operation<T> { T apply(Statements sql) throws SQLException; }

    private <T> T execute(boolean write, Operation<T> action) {
        return access.execute(jdbc -> {
            if (write) jdbc.requireTransaction();
            return action.apply(new Statements(jdbc, prefix));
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
        return execute(false, sql -> sql.jdbc().queryLimited("""
                SELECT w.id FROM #workflow w
                 WHERE w.id > ? AND w.workflow_status IN (?, ?)
                   AND EXISTS (SELECT 1 FROM #workflow_stage s JOIN #workflow_task t ON t.stage_id = s.id
                                WHERE s.workflow_id = w.id AND (t.task_status = 'WAITING'
                                    OR t.lease_until <= ? OR t.timeout_at <= ?))
                 ORDER BY w.id""".replace("#", prefix), limit,
                 row -> row.getString(1), after, WorkflowStatus.WAITING, WorkflowStatus.RUNNING, now, now));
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
