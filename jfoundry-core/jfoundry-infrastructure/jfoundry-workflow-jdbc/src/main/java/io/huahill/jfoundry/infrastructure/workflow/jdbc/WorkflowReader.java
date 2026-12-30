package io.huahill.jfoundry.infrastructure.workflow.jdbc;

import io.huahill.jfoundry.application.workflow.WorkflowEvent;
import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.domain.workflow.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.*;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static io.huahill.jfoundry.infrastructure.workflow.jdbc.Statements.*;

final class WorkflowReader {
    enum LockMode { NONE, FOR_UPDATE, SKIP_LOCKED }

    private static final int IN_CLAUSE_CHUNK_SIZE = 200;

    private final Statements sql;

    WorkflowReader(Statements sql) { this.sql = sql; }

    private record Header(String code, int capacity, int round, long version, WorkflowStatus status,
                          WorkflowContext context, Map<String, Boolean> conditions) {}

    private Header header(ResultSet row) throws SQLException {
        var decisions = new LinkedHashMap<String, Boolean>();
        WorkflowJson.decode(row.getString("decisions_json")).forEach((name, text) ->
                decisions.put(name, ContextKey.booleanKey(name).codec().decode(text)));
        return new Header(row.getString("workflow_code"), row.getInt("max_parallelism"), row.getInt("round_no"),
                row.getLong("row_version"), WorkflowStatus.valueOf(row.getString("workflow_status")),
                WorkflowContext.restore(WorkflowJson.decode(row.getString("context_json"))), decisions);
    }

    private record Branch(String id, String parent, int order, Stage stage, Mode mode, FailurePolicy policy,
                          String condition) {
        Group tree(Map<String, List<Branch>> groups, Map<String, List<Node>> leaves) {
            var children = new ArrayList<Node>(leaves.getOrDefault(id, List.of()));
            for (var child : groups.getOrDefault(id, List.of())) children.add(child.tree(groups, leaves));
            return new Group(stage.id(), mode, policy, condition, children);
        }
    }

    private record NumberedAttempt(int number, TaskAttempt attempt) {}

    private record RawTask(String id, String stageId, int order, Step step, TaskStatus status, int attemptCount,
                           java.time.Instant leaseUntil, java.time.Instant deadline, String checkpoint,
                           String system, String reference, Optional<CancellationReason> cancellation) {}

    Optional<WorkflowSnapshot> read(String id, LockMode lockMode) throws SQLException {
        String select = switch (lockMode) {
            case NONE -> "SELECT * FROM " + sql.prefix() + "workflow WHERE id = ?";
            case FOR_UPDATE -> sql.jdbc().dialect().selectForUpdate("*", sql.prefix() + "workflow", "id = ?");
            case SKIP_LOCKED -> sql.jdbc().dialect().selectForUpdateSkipLocked("*", sql.prefix() + "workflow", "id = ?");
        };
        boolean locked = lockMode != LockMode.NONE;
        var headers = sql.jdbc().query(select, this::header, id);
        if (headers.isEmpty()) return Optional.empty();
        var h = headers.getFirst();
        var branches = sql.query("SELECT * FROM #workflow_stage WHERE workflow_id = ?",
                row -> new Branch(row.getString("id"), text(row, "parent_stage_id"), row.getInt("order_num"),
                        new Stage(row.getString("stage_key"), StageStatus.valueOf(row.getString("stage_status")),
                                row.getLong("row_version")),
                        Mode.valueOf(row.getString("execution_mode")),
                        FailurePolicy.valueOf(row.getString("failure_policy")), text(row, "condition_code")), id);
        branches.sort(Comparator.comparingInt(Branch::order).thenComparing(branch -> branch.stage.id()));
        var groups = new LinkedHashMap<String, List<Branch>>();
        var stages = new LinkedHashMap<String, Stage>();
        var stageIds = new ArrayList<String>(branches.size());
        for (var branch : branches) {
            groups.computeIfAbsent(branch.parent, unused -> new ArrayList<>()).add(branch);
            stages.put(branch.stage.id(), branch.stage);
            stageIds.add(branch.id);
        }
        if (groups.getOrDefault("", List.of()).size() != 1) throw new IllegalStateException("Invalid workflow tree");
        var root = groups.get("").getFirst();

        var rawTasks = new ArrayList<RawTask>();
        for (int from = 0; from < stageIds.size(); from += IN_CLAUSE_CHUNK_SIZE) {
            var chunk = stageIds.subList(from, Math.min(stageIds.size(), from + IN_CLAUSE_CHUNK_SIZE));
            rawTasks.addAll(sql.query(
                    "SELECT * FROM #workflow_task WHERE stage_id IN (" + placeholders(chunk.size()) + ")",
                    row -> new RawTask(row.getString("id"), row.getString("stage_id"), row.getInt("order_num"),
                            step(row), TaskStatus.valueOf(row.getString("task_status")),
                            row.getInt("attempt_count"), instant(row, "lease_until"), instant(row, "timeout_at"),
                            text(row, "checkpoint_json"), text(row, "external_system"),
                            text(row, "external_task_ref"),
                            Optional.ofNullable(row.getString("cancellation_reason"))
                                    .map(CancellationReason::valueOf)),
                    chunk.toArray()));
        }
        rawTasks.sort(Comparator.comparingInt(RawTask::order).thenComparing(item -> item.step().key()));

        var rawHistory = new HashMap<String, List<NumberedAttempt>>();
        if (!rawTasks.isEmpty()) {
            var taskIds = new ArrayList<String>(rawTasks.size());
            for (var raw : rawTasks) taskIds.add(raw.id());
            for (int from = 0; from < taskIds.size(); from += IN_CLAUSE_CHUNK_SIZE) {
                var chunk = taskIds.subList(from, Math.min(taskIds.size(), from + IN_CLAUSE_CHUNK_SIZE));
                sql.query(
                        "SELECT * FROM #workflow_task_attempt WHERE task_id IN (" + placeholders(chunk.size()) + ")",
                        row -> rawHistory.computeIfAbsent(row.getString("task_id"), unused -> new ArrayList<>()).add(
                                new NumberedAttempt(row.getInt("attempt_no"), new TaskAttempt(row.getString("id"),
                                        row.getString("worker_id"), instant(row, "started_at"),
                                        instant(row, "finished_at"), TaskStatus.valueOf(row.getString("outcome")),
                                        OutcomeCertainty.valueOf(row.getString("certainty")),
                                        text(row, "error_message")))),
                        chunk.toArray());
            }
        }
        var history = new HashMap<String, List<TaskAttempt>>(rawHistory.size());
        rawHistory.forEach((taskId, attempts) -> {
            if (attempts.size() > 1) attempts.sort(Comparator.comparingInt(NumberedAttempt::number));
            var ordered = new ArrayList<TaskAttempt>(attempts.size());
            for (var entry : attempts) ordered.add(entry.attempt());
            history.put(taskId, ordered);
        });

        var leaves = new HashMap<String, List<Node>>();
        var tasks = new LinkedHashMap<String, Task>(rawTasks.size());
        for (var raw : rawTasks) {
            var task = new Task(raw.id(), raw.step(), raw.status(), raw.attemptCount(),
                    history.getOrDefault(raw.id(), List.of()), raw.leaseUntil(), raw.deadline(),
                    raw.checkpoint(), raw.system(), raw.reference(), raw.cancellation());
            leaves.computeIfAbsent(raw.stageId(), unused -> new ArrayList<>()).add(raw.step());
            if (tasks.put(raw.step().key(), task) != null) {
                throw new IllegalStateException("Duplicate task " + raw.step().key());
            }
        }
        var events = sql.query("SELECT * FROM #workflow_event WHERE workflow_id = ? ORDER BY event_no",
                row -> new WorkflowEvent(id, row.getLong("event_no"),
                        WorkflowEvent.Kind.valueOf(row.getString("event_type")), instant(row, "occurred_at"),
                        row.getInt("round_no")), id);
        var definition = new WorkflowDefinition(h.code, root.tree(groups, leaves), h.capacity);
        var workflow = new Workflow(id, definition, h.status, stages, h.context, h.round);
        if (!locked) {
            var versions = sql.query("SELECT row_version FROM #workflow WHERE id = ?", row -> row.getLong(1), id);
            if (versions.isEmpty() || versions.getFirst() != h.version) throw new ConcurrentModificationException(id);
        }
        return Optional.of(new WorkflowSnapshot(workflow, h.version, tasks, h.conditions, events));
    }

    private static String placeholders(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    private Step step(ResultSet row) throws SQLException {
        return new Step(row.getString("task_key"), row.getString("handler_code"), text(row,"condition_code"),
                text(row,"payload_json"), new TaskPolicy(TaskTransactionMode.valueOf(row.getString("transaction_mode")),
                ReplayPolicy.valueOf(row.getString("replay_policy")), row.getInt("max_attempts"),
                Duration.parse(row.getString("backoff_duration")), row.getBoolean("exponential"),
                Duration.parse(row.getString("execution_timeout"))));
    }
}
