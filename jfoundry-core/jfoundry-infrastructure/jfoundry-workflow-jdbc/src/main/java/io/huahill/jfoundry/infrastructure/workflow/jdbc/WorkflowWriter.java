package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.domain.identifier.UuidV7;
import io.huahill.jfoundry.domain.workflow.Task;
import io.huahill.jfoundry.domain.workflow.TaskAttempt;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition.Group;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition.Step;
import org.jspecify.annotations.Nullable;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

record WorkflowWriter(Statements sql) {
    private static final String INSERT_STAGE = """
            INSERT INTO #workflow_stage (id,workflow_id,parent_stage_id,stage_key,order_num,
                execution_mode,failure_policy,condition_code,stage_status,row_version)
            VALUES (?,?,?,?,?,?,?,?,?,?)
            """;

    private static final String INSERT_TASK = """
            INSERT INTO #workflow_task (id,stage_id,task_key,order_num,handler_code,condition_code,
                payload_json,checkpoint_json,task_status,transaction_mode,replay_policy,max_attempts,
                backoff_duration,exponential,execution_timeout,attempt_count,lease_until,timeout_at,
                external_system,external_task_ref,cancellation_reason)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """;

    private static final String INSERT_ATTEMPT = """
            INSERT INTO #workflow_task_attempt (id,task_id,attempt_no,worker_id,started_at,finished_at,
                outcome,certainty,error_message) VALUES (?,?,?,?,?,?,?,?,?)
            """;

    private static final String UPDATE_STAGE = """
            UPDATE #workflow_stage SET stage_status=?,row_version=?
            WHERE workflow_id=? AND stage_key=? AND row_version<?
            """;

    private static final String UPDATE_TASK = """
            UPDATE #workflow_task SET task_status=?,attempt_count=?,checkpoint_json=?,lease_until=?,
                timeout_at=?,external_system=?,external_task_ref=?,cancellation_reason=? WHERE id=?
            """;

    private static final String UPDATE_ATTEMPT = """
            UPDATE #workflow_task_attempt SET finished_at=?,outcome=?,certainty=?,error_message=?
            WHERE id=? AND task_id=? AND outcome IN ('RUNNING','WAITING_ASYNC')
            """;

    private static final String INSERT_EVENT = """
            INSERT INTO #workflow_event (id,workflow_id,event_no,event_type,occurred_at,round_no)
            VALUES (?,?,?,?,?,?)
            """;

    void insert(WorkflowSnapshot snapshot) throws SQLException {
        var flow = snapshot.workflow();
        var definition = flow.definition();
        sql.write("""
                INSERT INTO #workflow (id,workflow_code,workflow_status,max_parallelism,row_version,round_no,
                    context_json,decisions_json,created_time,updated_time)
                VALUES (?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, flow.id(), definition.code(), flow.status(), definition.maxParallelism(), snapshot.version(),
                flow.round(), WorkflowJson.encode(flow.context().encoded()), WorkflowJson.encode(snapshot.conditions()));
        var stageRows = new ArrayList<@Nullable Object[]>();
        var taskRows = new ArrayList<@Nullable Object[]>();
        var attemptRows = new ArrayList<@Nullable Object[]>();
        collectGroup(snapshot, definition.root(), null, 1, stageRows, taskRows, attemptRows);
        taskRows.sort(Comparator.comparing(row -> String.valueOf(row[0])));
        attemptRows.sort(Comparator.comparing(row -> String.valueOf(row[0])));
        sql.writeBatch(INSERT_STAGE, stageRows);
        sql.writeBatch(INSERT_TASK, taskRows);
        sql.writeBatch(INSERT_ATTEMPT, attemptRows);
        insertEvents(flow.id(), snapshot.events(), 0L);
    }

    private void collectGroup(WorkflowSnapshot snapshot, Group group, @Nullable String parent, int order,
                              List<@Nullable Object[]> stageRows, List<@Nullable Object[]> taskRows,
                              List<@Nullable Object[]> attemptRows) {
        var flow = snapshot.workflow();
        var stage = flow.stages().get(group.key());
        String id = UuidV7.generateString();
        stageRows.add(new @Nullable Object[] {
                id, flow.id(), parent, group.key(), order, group.mode(), group.policy(), group.condition(),
                stage.status(), stage.version()
        });
        int index = 0;
        for (var child : group.children()) {
            index++;
            switch (child) {
                case Group nested -> collectGroup(snapshot, nested, id, index, stageRows, taskRows, attemptRows);
                case Step step -> collectTask(snapshot.tasks().get(step.key()), id, index, taskRows, attemptRows);
            }
        }
    }

    private void collectTask(Task task, String stage, int order, List<@Nullable Object[]> taskRows,
                             List<@Nullable Object[]> attemptRows) {
        var step = task.step();
        var policy = step.policy();
        taskRows.add(new @Nullable Object[] {
                task.id(), stage, step.key(), order, step.handler(), step.condition(), step.input(),
                task.checkpoint(), task.status(), policy.transactionMode(), policy.replay(), policy.maxAttempts(),
                policy.backoff().toString(), policy.exponential(), policy.executionTimeout().toString(),
                task.attemptsInRound(), task.leaseUntil(), task.deadline(), task.system(), task.reference(),
                task.cancellation().orElse(null)
        });
        for (int i = 0; i < task.attempts().size(); i++) {
            attemptRows.add(attemptInsertRow(task.id(), i + 1, task.attempts().get(i)));
        }
    }

    void update(@Nullable WorkflowSnapshot previous, WorkflowSnapshot snapshot) throws SQLException {
        var flow = snapshot.workflow();
        int changed = sql.write("""
                UPDATE #workflow SET workflow_status=?,row_version=?,round_no=?,context_json=?,decisions_json=?,
                    updated_time=CURRENT_TIMESTAMP WHERE id=? AND row_version=?
                """, flow.status(), snapshot.version(), flow.round(), WorkflowJson.encode(flow.context().encoded()),
                WorkflowJson.encode(snapshot.conditions()), flow.id(), snapshot.version() - 1);
        if (changed != 1) throw new ConcurrentModificationException(flow.id());

        var previousStages = previous == null ? null : previous.workflow().stages();
        var stageRows = new ArrayList<@Nullable Object[]>(flow.stages().size());
        for (var stage : flow.stages().values()) {
            if (stage.version() <= 0) continue;
            if (previousStages != null && stage.equals(previousStages.get(stage.id()))) continue;
            stageRows.add(new @Nullable Object[] {
                    stage.status(), stage.version(), flow.id(), stage.id(), stage.version()
            });
        }
        stageRows.sort(Comparator.comparing(row -> String.valueOf(row[3])));
        sql.writeBatch(UPDATE_STAGE, stageRows);

        var previousTasks = previous == null ? null : previous.tasks();
        var taskRows = new ArrayList<@Nullable Object[]>(snapshot.tasks().size());
        var tasksWithAttempts = new ArrayList<Task>();
        for (var entry : snapshot.tasks().entrySet()) {
            var task = entry.getValue();
            var prior = previousTasks == null ? null : previousTasks.get(entry.getKey());
            if (prior == null || !task.equals(prior)) {
                taskRows.add(new @Nullable Object[] {
                        task.status(), task.attemptsInRound(), task.checkpoint(), task.leaseUntil(),
                        task.deadline(), task.system(), task.reference(), task.cancellation().orElse(null), task.id()
                });
            }
            if (!task.attempts().isEmpty() && (prior == null || !task.attempts().equals(prior.attempts()))) {
                tasksWithAttempts.add(task);
            }
        }
        taskRows.sort(Comparator.comparing(row -> String.valueOf(row[8])));
        sql.writeBatch(UPDATE_TASK, taskRows);

        syncAttempts(flow.id(), previous, tasksWithAttempts);
        appendEvents(previous, snapshot);
    }

    private void syncAttempts(String workflowId, @Nullable WorkflowSnapshot previous,
                              List<Task> tasksWithAttempts) throws SQLException {
        if (tasksWithAttempts.isEmpty()) return;
        var existingOutcomes = new HashMap<String, String>();
        if (previous != null) {
            for (var priorTask : previous.tasks().values()) {
                for (var attempt : priorTask.attempts()) {
                    existingOutcomes.put(attemptKey(priorTask.id(), attempt.id()), attempt.outcome().name());
                }
            }
        } else {
            sql.query("""
                    SELECT a.task_id, a.id, a.outcome
                    FROM #workflow_task_attempt a
                    JOIN #workflow_task t ON t.id = a.task_id
                    JOIN #workflow_stage s ON s.id = t.stage_id
                    WHERE s.workflow_id = ?
                    """, row -> existingOutcomes.put(
                            attemptKey(row.getString(1), row.getString(2)), row.getString(3)), workflowId);
        }

        var insertRows = new ArrayList<@Nullable Object[]>();
        var updateEntries = new ArrayList<Map.Entry<String, @Nullable Object[]>>();
        for (var task : tasksWithAttempts) {
            var last = task.latest();
            var existing = existingOutcomes.get(attemptKey(task.id(), last.id()));
            if (existing == null) {
                insertRows.add(attemptInsertRow(task.id(), task.attempts().size(), last));
            } else if (!existing.equals(last.outcome().name())) {
                updateEntries.add(Map.entry(last.id(), new @Nullable Object[] {
                        last.finished(), last.outcome(), last.certainty(), last.detail(), last.id(), task.id()
                }));
            }
        }
        insertRows.sort(Comparator.comparing(row -> String.valueOf(row[0])));
        updateEntries.sort(Comparator.comparing(Map.Entry::getKey));
        var updateRows = new ArrayList<@Nullable Object[]>(updateEntries.size());
        for (var entry : updateEntries) {
            updateRows.add(entry.getValue());
        }
        sql.writeBatch(INSERT_ATTEMPT, insertRows);
        int[] counts = sql.writeBatch(UPDATE_ATTEMPT, updateRows);
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == 0) throw new ConcurrentModificationException(updateEntries.get(i).getKey());
        }
    }

    private static String attemptKey(String taskId, String attemptId) {
        return taskId + "\0" + attemptId;
    }

    private static @Nullable Object[] attemptInsertRow(String taskId, int order, TaskAttempt attempt) {
        return new @Nullable Object[] {
                attempt.id(), taskId, order, attempt.worker(), attempt.started(), attempt.finished(),
                attempt.outcome(), attempt.certainty(), attempt.detail()
        };
    }

    private void appendEvents(@Nullable WorkflowSnapshot previous, WorkflowSnapshot snapshot) throws SQLException {
        var id = snapshot.workflow().id();
        long current;
        if (previous != null) {
            var priorEvents = previous.events();
            current = priorEvents.isEmpty() ? 0L : priorEvents.getLast().number();
            if (snapshot.events().size() <= priorEvents.size()) return;
        } else {
            current = sql.query("SELECT MAX(event_no) FROM #workflow_event WHERE workflow_id=?",
                    row -> row.getLong(1), id).getFirst();
        }
        insertEvents(id, snapshot.events(), current);
    }

    private void insertEvents(String id, List<io.huahill.jfoundry.application.workflow.WorkflowEvent> events,
                              long afterEventNo) throws SQLException {
        var rows = new ArrayList<@Nullable Object[]>();
        var sorted = new ArrayList<>(events);
        sorted.sort(Comparator.comparingLong(io.huahill.jfoundry.application.workflow.WorkflowEvent::number));
        for (var event : sorted) {
            if (event.number() <= afterEventNo) continue;
            rows.add(new @Nullable Object[] {
                    UuidV7.generateString(), id, event.number(), event.kind(), event.occurredAt(), event.round()
            });
        }
        sql.writeBatch(INSERT_EVENT, rows);
    }
}
