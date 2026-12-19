package io.huahill.jfoundry.infrastructure.workflow.relational;

import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.domain.workflow.Task;
import io.huahill.jfoundry.domain.workflow.TaskAttempt;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition.Group;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition.Step;
import org.jspecify.annotations.Nullable;

import java.sql.SQLException;
import java.util.ConcurrentModificationException;
import java.util.UUID;

record WorkflowWriter(Statements sql) {
    void insert(WorkflowSnapshot snapshot) throws SQLException {
        var flow = snapshot.workflow();
        var definition = flow.definition();
        sql.write("""
                INSERT INTO #workflow (id,workflow_code,workflow_status,max_parallelism,row_version,round_no,
                    context_json,decisions_json,created_time,updated_time)
                VALUES (?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)
                """, flow.id(), definition.code(), flow.status(), definition.maxParallelism(), snapshot.version(),
                flow.round(), WorkflowJson.encode(flow.context().encoded()), WorkflowJson.encode(snapshot.conditions()));
        insertGroup(snapshot, definition.root(), null, 1);
        appendEvents(snapshot);
    }

    private void insertGroup(WorkflowSnapshot snapshot, Group group, @Nullable String parent, int order)
            throws SQLException {
        var flow = snapshot.workflow();
        var stage = flow.stages().get(group.key());
        String id = UUID.randomUUID().toString();
        sql.write("""
                INSERT INTO #workflow_stage (id,workflow_id,parent_stage_id,stage_key,order_num,
                    execution_mode,failure_policy,condition_code,stage_status,row_version)
                VALUES (?,?,?,?,?,?,?,?,?,?)
                """, id, flow.id(), parent, group.key(), order, group.mode(), group.policy(), group.condition(),
                stage.status(), stage.version());
        int index = 0;
        for (var child : group.children()) {
            index++;
            switch (child) {
                case Group nested -> insertGroup(snapshot, nested, id, index);
                case Step step -> insertTask(snapshot.tasks().get(step.key()), id, index);
            }
        }
    }

    private void insertTask(Task task, String stage, int order) throws SQLException {
        var step = task.step();
        var policy = step.policy();
        sql.write("""
                INSERT INTO #workflow_task (id,stage_id,task_key,order_num,handler_code,condition_code,
                    payload_json,checkpoint_json,task_status,transaction_mode,replay_policy,max_attempts,
                    backoff_duration,exponential,execution_timeout,attempt_count,lease_until,timeout_at,
                    external_system,external_task_ref,cancellation_reason)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, task.id(), stage, step.key(), order, step.handler(), step.condition(), step.input(),
                task.checkpoint(), task.status(), policy.transactionMode(), policy.replay(), policy.maxAttempts(),
                policy.backoff().toString(), policy.exponential(), policy.executionTimeout().toString(),
                task.attemptsInRound(), task.leaseUntil(), task.deadline(), task.system(), task.reference(),
                task.cancellation().orElse(null));
        for (int i = 0; i < task.attempts().size(); i++) insertAttempt(task.id(), i + 1, task.attempts().get(i));
    }

    void update(WorkflowSnapshot snapshot) throws SQLException {
        var flow = snapshot.workflow();
        int changed = sql.write("""
                UPDATE #workflow SET workflow_status=?,row_version=?,round_no=?,context_json=?,decisions_json=?,
                    updated_time=CURRENT_TIMESTAMP WHERE id=? AND row_version=?
                """, flow.status(), snapshot.version(), flow.round(), WorkflowJson.encode(flow.context().encoded()),
                WorkflowJson.encode(snapshot.conditions()), flow.id(), snapshot.version() - 1);
        if (changed != 1) throw new ConcurrentModificationException(flow.id());
        for (var stage : flow.stages().values()) {
            sql.write("""
                    UPDATE #workflow_stage SET stage_status=?,row_version=?
                    WHERE workflow_id=? AND stage_key=? AND row_version<?
                    """, stage.status(), stage.version(), flow.id(), stage.id(), stage.version());
        }
        for (var task : snapshot.tasks().values()) updateTask(task);
        appendEvents(snapshot);
    }

    private void updateTask(Task task) throws SQLException {
        sql.write("""
                UPDATE #workflow_task SET task_status=?,attempt_count=?,checkpoint_json=?,lease_until=?,
                    timeout_at=?,external_system=?,external_task_ref=?,cancellation_reason=? WHERE id=?
                """, task.status(), task.attemptsInRound(), task.checkpoint(), task.leaseUntil(), task.deadline(),
                task.system(), task.reference(), task.cancellation().orElse(null), task.id());
        if (task.attempts().isEmpty()) return;
        var last = task.latest();
        var existing = sql.query("SELECT outcome FROM #workflow_task_attempt WHERE id=? AND task_id=?",
                row -> row.getString(1), last.id(), task.id());
        if (existing.isEmpty()) {
            insertAttempt(task.id(), task.attempts().size(), last);
        } else if (!existing.getFirst().equals(last.outcome().name())) {
            int changed = sql.write("""
                    UPDATE #workflow_task_attempt SET finished_at=?,outcome=?,certainty=?,error_message=?
                    WHERE id=? AND task_id=? AND outcome IN ('RUNNING','WAITING_ASYNC')
                    """, last.finished(), last.outcome(), last.certainty(), last.detail(), last.id(), task.id());
            if (changed != 1) throw new ConcurrentModificationException(last.id());
        }
    }

    private void insertAttempt(String taskId, int order, TaskAttempt attempt) throws SQLException {
        sql.write("""
                INSERT INTO #workflow_task_attempt (id,task_id,attempt_no,worker_id,started_at,finished_at,
                    outcome,certainty,error_message) VALUES (?,?,?,?,?,?,?,?,?)
                """, attempt.id(), taskId, order, attempt.worker(), attempt.started(), attempt.finished(),
                attempt.outcome(), attempt.certainty(), attempt.detail());
    }

    private void appendEvents(WorkflowSnapshot snapshot) throws SQLException {
        var id = snapshot.workflow().id();
        var current = sql.query("SELECT MAX(event_no) FROM #workflow_event WHERE workflow_id=?",
                row -> row.getLong(1), id).getFirst();
        for (var event : snapshot.events()) {
            if (event.number() <= current) continue;
            sql.write("""
                    INSERT INTO #workflow_event (id,workflow_id,event_no,event_type,occurred_at,round_no)
                    VALUES (?,?,?,?,?,?)
                    """, UUID.randomUUID().toString(), id, event.number(), event.kind(), event.occurredAt(), event.round());
        }
    }
}
