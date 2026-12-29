package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.application.workflow.TransientWorkflowStoreException;
import io.huahill.jfoundry.application.workflow.WaitingExternalTask;
import io.huahill.jfoundry.application.workflow.WorkflowOpenWork;
import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.domain.workflow.TaskStatus;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.schema.SchemaContractProvider;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;
import org.jspecify.annotations.Nullable;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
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
    public void requireCurrent(String workflowId, String taskKey, String taskId,
                               String attemptId, String worker, Instant now) {
        Objects.requireNonNull(workflowId, "workflowId must not be null");
        Objects.requireNonNull(taskKey, "taskKey must not be null");
        Objects.requireNonNull(taskId, "taskId must not be null");
        Objects.requireNonNull(attemptId, "attemptId must not be null");
        Objects.requireNonNull(worker, "worker must not be null");
        Objects.requireNonNull(now, "now must not be null");
        execute(false, sql -> {
            record LeaseRow(TaskStatus status, Instant leaseUntil, Instant deadline,
                            int attemptNo, @Nullable String attemptId, @Nullable String workerId) {}
            var rows = sql.query("""
                    SELECT t.task_status, t.lease_until, t.timeout_at,
                           a.attempt_no, a.id AS attempt_id, a.worker_id
                      FROM #workflow_task t
                      JOIN #workflow_stage s ON s.id = t.stage_id
                      LEFT JOIN #workflow_task_attempt a ON a.task_id = t.id
                     WHERE t.id = ? AND s.workflow_id = ? AND t.task_key = ?""",
                    row -> new LeaseRow(
                            TaskStatus.valueOf(row.getString("task_status")),
                            Statements.instant(row, "lease_until"),
                            Statements.instant(row, "timeout_at"),
                            row.getInt("attempt_no"),
                            row.getString("attempt_id"),
                            row.getString("worker_id")),
                    taskId, workflowId, taskKey);
            if (rows.isEmpty()) throw new NoSuchElementException(workflowId);
            var first = rows.getFirst();
            if (first.status() != TaskStatus.RUNNING) throw new IllegalStateException("NOT_RUNNING");
            LeaseRow latest = null;
            for (var row : rows) {
                if (row.attemptId() != null && (latest == null || row.attemptNo() > latest.attemptNo())) {
                    latest = row;
                }
            }
            if (latest == null || !attemptId.equals(latest.attemptId())) {
                throw new IllegalStateException("STALE_ATTEMPT");
            }
            if (!worker.equals(latest.workerId())) {
                throw new IllegalStateException("NOT_OWNER");
            }
            if (!now.isBefore(first.leaseUntil()) || !now.isBefore(first.deadline())) {
                throw new IllegalStateException("EXPIRED");
            }
            return null;
        });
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

    @Override
    public List<WaitingExternalTask> waitingExternalTasks(String externalSystem, String afterTaskId, int limit) {
        Objects.requireNonNull(externalSystem, "externalSystem must not be null");
        Objects.requireNonNull(afterTaskId, "afterTaskId must not be null");
        if (limit <= 0) throw new IllegalArgumentException("Invalid page size");
        return execute(false, sql -> sql.jdbc().queryLimited("""
                SELECT t.id AS task_id, s.workflow_id, t.task_key, t.external_system, t.external_task_ref,
                       (SELECT a.id FROM #workflow_task_attempt a WHERE a.task_id = t.id
                         ORDER BY a.attempt_no DESC LIMIT 1) AS attempt_id,
                       t.timeout_at
                  FROM #workflow_task t
                  JOIN #workflow_stage s ON s.id = t.stage_id
                 WHERE t.task_status = 'WAITING_ASYNC'
                   AND t.external_system = ?
                   AND t.id > ?
                 ORDER BY t.id""".replace("#", prefix), limit,
                JdbcWorkflowStore::readExternalTask, externalSystem, afterTaskId));
    }

    @Override
    public Optional<WaitingExternalTask> findExternalTask(String taskId) {
        Objects.requireNonNull(taskId, "taskId must not be null");
        return execute(false, sql -> sql.query("""
                SELECT t.id AS task_id, s.workflow_id, t.task_key, t.external_system, t.external_task_ref,
                       (SELECT a.id FROM #workflow_task_attempt a WHERE a.task_id = t.id
                         ORDER BY a.attempt_no DESC LIMIT 1) AS attempt_id,
                       t.timeout_at
                  FROM #workflow_task t
                  JOIN #workflow_stage s ON s.id = t.stage_id
                 WHERE t.id = ?""", JdbcWorkflowStore::readExternalTask, taskId).stream().findFirst());
    }

    @Override
    public Optional<String> findTaskCheckpoint(String taskId) {
        Objects.requireNonNull(taskId, "taskId must not be null");
        return execute(false, sql -> sql.query(
                "SELECT checkpoint_json FROM #workflow_task WHERE id = ?",
                row -> Statements.text(row, "checkpoint_json"), taskId).stream()
                .filter(value -> !value.isEmpty())
                .findFirst());
    }

    @Override
    public WorkflowOpenWork openWork() {
        return execute(false, sql -> {
            long stages = sql.query(
                    "SELECT COUNT(*) FROM #workflow_stage WHERE stage_status IN ('WAITING', 'RUNNING')",
                    row -> row.getLong(1)).getFirst();
            long tasks = sql.query(
                    "SELECT COUNT(*) FROM #workflow_task WHERE task_status IN ('WAITING', 'RUNNING', 'RETRY_WAIT', 'WAITING_ASYNC')",
                    row -> row.getLong(1)).getFirst();
            return new WorkflowOpenWork(stages, tasks);
        });
    }

    private static WaitingExternalTask readExternalTask(ResultSet row) throws SQLException {
        return new WaitingExternalTask(
                row.getString("task_id"),
                row.getString("workflow_id"),
                row.getString("task_key"),
                Statements.text(row, "external_system"),
                Statements.text(row, "external_task_ref"),
                Statements.text(row, "attempt_id"),
                Statements.instant(row, "timeout_at"));
    }
}
