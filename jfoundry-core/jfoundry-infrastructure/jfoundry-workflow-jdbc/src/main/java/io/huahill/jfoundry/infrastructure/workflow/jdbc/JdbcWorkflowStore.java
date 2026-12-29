package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.application.workflow.TransientWorkflowStoreException;
import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/// Shared row mapping for transaction-bound JPA and MyBatis sessions. The caller owns the transaction.
public class JdbcWorkflowStore implements WorkflowStore, SchemaContractProvider {
    private final JdbcConnectionAccess access;
    private final String prefix;

    public JdbcWorkflowStore(JdbcConnectionAccess access) {
        this(access, TablePrefix.DEFAULT);
    }

    public JdbcWorkflowStore(JdbcConnectionAccess access, String prefix) {
        this.access = Objects.requireNonNull(access);
        this.prefix = TablePrefix.validate(prefix);
    }

    /// Returns the configured SQL table prefix for the five workflow tables.
    @Override
    public String tablePrefix() {
        return prefix;
    }

    @Override
    public SchemaDefinition schemaDefinition() {
        return WorkflowSchemaContract.definition();
    }

    @FunctionalInterface
    private interface Operation<T> { T apply(Statements sql) throws SQLException; }

    private <T> T execute(boolean write, Operation<T> action) {
        try {
            return access.execute(jdbc -> {
                if (write) jdbc.requireTransaction();
                return action.apply(new Statements(jdbc, prefix));
            });
        } catch (RuntimeException failure) {
            if (isTransientContention(failure)) {
                throw new TransientWorkflowStoreException("Transient workflow store contention", failure);
            }
            throw failure;
        }
    }

    static boolean isTransientContention(Throwable failure) {
        Throwable cursor = failure;
        while (cursor != null) {
            if (cursor instanceof SQLException sql) {
                SQLException next = sql;
                while (next != null) {
                    String state = next.getSQLState();
                    int code = next.getErrorCode();
                    if ("40001".equals(state) || "40P01".equals(state) || code == 1213 || code == 1205) {
                        return true;
                    }
                    next = next.getNextException();
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    @Override
    public Optional<WorkflowSnapshot> find(String id) {
        return execute(false, sql -> new WorkflowReader(sql).read(id, WorkflowReader.LockMode.NONE));
    }

    @Override
    public Optional<WorkflowSnapshot> lock(String id) {
        return execute(true, sql -> new WorkflowReader(sql).read(id, WorkflowReader.LockMode.FOR_UPDATE));
    }

    @Override
    public Optional<WorkflowSnapshot> tryLock(String id) {
        return execute(true, sql -> new WorkflowReader(sql).read(id, WorkflowReader.LockMode.SKIP_LOCKED));
    }

    @Override
    public List<String> candidates(Instant now, String after, int limit) {
        if (limit <= 0) throw new IllegalArgumentException("Invalid page size");
        return execute(false, sql -> sql.jdbc().queryLimited("""
                SELECT w.id
                  FROM #workflow w
                 WHERE w.id > ? AND w.workflow_status IN (?, ?)
                   AND EXISTS (
                       SELECT 1
                         FROM #workflow_stage s
                         JOIN #workflow_task t ON t.stage_id = s.id
                        WHERE s.workflow_id = w.id
                          AND (t.task_status = 'WAITING'
                            OR (t.task_status = 'RETRY_WAIT' AND t.timeout_at <= ?))
                   )
                   AND (
                       NOT EXISTS (
                           SELECT 1
                             FROM #workflow_stage s
                             JOIN #workflow_task t ON t.stage_id = s.id
                            WHERE s.workflow_id = w.id
                              AND (t.task_status IN ('RUNNING', 'WAITING_ASYNC')
                                OR (t.task_status = 'RETRY_WAIT' AND t.timeout_at > ?))
                       )
                       OR (
                           EXISTS (
                               SELECT 1
                                 FROM #workflow_stage s
                                WHERE s.workflow_id = w.id
                                  AND s.execution_mode = 'PARALLEL'
                           )
                           AND (
                               SELECT COUNT(*)
                                 FROM #workflow_stage s
                                 JOIN #workflow_task t ON t.stage_id = s.id
                                WHERE s.workflow_id = w.id
                                  AND t.task_status = 'RUNNING'
                           ) < w.max_parallelism
                       )
                   )
                 ORDER BY w.id""".replace("#", prefix), limit,
                 row -> row.getString(1), after, WorkflowStatus.WAITING, WorkflowStatus.RUNNING, now, now));
    }

    @Override
    public List<String> expiredCandidates(Instant now, String after, int limit) {
        if (limit <= 0) throw new IllegalArgumentException("Invalid page size");
        return execute(false, sql -> sql.jdbc().queryLimited("""
                SELECT w.id FROM #workflow w
                 WHERE w.id > ? AND w.workflow_status = ?
                   AND EXISTS (
                       SELECT 1 FROM #workflow_stage s JOIN #workflow_task t ON t.stage_id = s.id
                        WHERE s.workflow_id = w.id
                          AND ((t.task_status = 'RUNNING' AND (t.lease_until <= ? OR t.timeout_at <= ?))
                            OR (t.task_status = 'WAITING_ASYNC' AND t.timeout_at <= ?))
                   )
                 ORDER BY w.id""".replace("#", prefix), limit,
                 row -> row.getString(1), after, WorkflowStatus.RUNNING, now, now, now));
    }

    @Override
    public void insert(WorkflowSnapshot snapshot) {
        execute(true, sql -> { new WorkflowWriter(sql).insert(snapshot); return true; });
    }

    @Override
    public void update(WorkflowSnapshot snapshot) {
        execute(true, sql -> { new WorkflowWriter(sql).update(null, snapshot); return true; });
    }

    @Override
    public void update(WorkflowSnapshot previous, WorkflowSnapshot next) {
        execute(true, sql -> { new WorkflowWriter(sql).update(previous, next); return true; });
    }
}
