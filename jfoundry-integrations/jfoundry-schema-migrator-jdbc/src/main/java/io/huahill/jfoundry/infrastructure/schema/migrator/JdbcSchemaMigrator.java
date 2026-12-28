package io.huahill.jfoundry.infrastructure.schema.migrator;

import io.huahill.jfoundry.infrastructure.schema.DialectScript;
import io.huahill.jfoundry.infrastructure.schema.InspectionStatus;
import io.huahill.jfoundry.infrastructure.schema.JdbcSchemaInspector;
import io.huahill.jfoundry.infrastructure.schema.MigrationPlan;
import io.huahill.jfoundry.infrastructure.schema.MigrationStep;
import io.huahill.jfoundry.infrastructure.schema.PlannedStep;
import io.huahill.jfoundry.infrastructure.schema.PlannedStepDisposition;
import io.huahill.jfoundry.infrastructure.schema.RequirementFinding;
import io.huahill.jfoundry.infrastructure.schema.RequirementStatus;
import io.huahill.jfoundry.infrastructure.schema.SchemaDefinition;
import io.huahill.jfoundry.infrastructure.schema.SchemaMigrator;
import io.huahill.jfoundry.infrastructure.schema.SchemaPlanner;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaReport;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/// Pure-JDBC {@link SchemaMigrator} providing database-scoped locking, lock-interior re-inspection
/// and replanning, history drift detection, independent migration connections, and per-step
/// postcondition verification.
public final class JdbcSchemaMigrator implements SchemaMigrator {

    public static final Duration DEFAULT_LOCK_TIMEOUT = Duration.ofSeconds(30);
    public static final Duration DEFAULT_STATEMENT_TIMEOUT = Duration.ofSeconds(120);

    private final DataSource dataSource;
    private final JdbcSchemaInspector inspector;
    private final Duration lockTimeout;
    private final Duration statementTimeout;
    private final ClassLoader classLoader;
    private final StepHook stepHook;

    public JdbcSchemaMigrator(DataSource dataSource) {
        this(dataSource, new JdbcSchemaInspector(), DEFAULT_LOCK_TIMEOUT, DEFAULT_STATEMENT_TIMEOUT,
                JdbcSchemaMigrator.class.getClassLoader(), StepHook.NOOP);
    }

    public JdbcSchemaMigrator(DataSource dataSource, Duration lockTimeout, Duration statementTimeout) {
        this(dataSource, new JdbcSchemaInspector(), lockTimeout, statementTimeout,
                JdbcSchemaMigrator.class.getClassLoader(), StepHook.NOOP);
    }

    JdbcSchemaMigrator(DataSource dataSource,
                       JdbcSchemaInspector inspector,
                       Duration lockTimeout,
                       Duration statementTimeout,
                       ClassLoader classLoader,
                       StepHook stepHook) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource must not be null");
        this.inspector = Objects.requireNonNull(inspector, "inspector must not be null");
        this.lockTimeout = Objects.requireNonNull(lockTimeout, "lockTimeout must not be null");
        this.statementTimeout = Objects.requireNonNull(statementTimeout, "statementTimeout must not be null");
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader must not be null");
        this.stepHook = Objects.requireNonNull(stepHook, "stepHook must not be null");
    }

    @Override
    public MigrationOutcome migrate(SchemaTarget target, SchemaDefinition definition, SchemaPolicy policy) {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(policy, "policy must not be null");

        var executedStepIds = new ArrayList<String>();
        var skippedStepIds = new ArrayList<String>();
        var failedStepIds = new ArrayList<String>();
        boolean mutationStarted = false;

        try {
            var lockOpt = JdbcSchemaLock.tryAcquire(dataSource, target, lockTimeout);
            if (lockOpt.isEmpty()) {
                // Never bypass the lock. Re-inspect read-only so caller still performs final verification.
                SchemaReport report = inspector.inspect(dataSource, target, definition);
                var errors = new ArrayList<>(report.errors());
                errors.add("Timed out waiting " + lockTimeout + " for schema migration lock on target '"
                        + target.targetId() + "'; re-checked read-only without concurrent DDL.");
                SchemaReport lockedReport = new SchemaReport(
                        report.target(), report.capability(), report.dialectId(), report.databaseVersion(),
                        report.databaseMajorVersion(), report.inspectionStatus(), report.findings(), errors, false);
                return new MigrationOutcome(
                        target, definition.capability(), List.of(), List.of(), List.of(), lockedReport, true);
            }

            try (JdbcSchemaLock.LockHandle lock = lockOpt.get()) {
                String dialectId = lock.dialectId();
                String targetScope = lock.canonicalScope();

                // 1. Re-inspect physical state inside the lock.
                SchemaReport insideReport = inspector.inspect(dataSource, target, definition);
                if (!insideReport.errors().isEmpty() || insideReport.inspectionStatus() == InspectionStatus.INCOMPLETE) {
                    return new MigrationOutcome(
                            target, definition.capability(), List.of(), List.of(), List.of(), insideReport, false);
                }

                // 2. Check existing history for checksum drift or history-vs-physical conflict before writing.
                Map<String, JdbcSchemaHistory.HistoryRecord> priorHistory;
                try (Connection historyConn = dataSource.getConnection()) {
                    historyConn.setAutoCommit(true);
                    priorHistory = JdbcSchemaHistory.readSucceeded(
                            historyConn, target, definition.capability(), targetScope, dialectId);
                }
                List<String> driftErrors = detectDrift(definition, insideReport, priorHistory, dialectId);
                if (!driftErrors.isEmpty()) {
                    var driftedReport = new SchemaReport(
                            insideReport.target(), insideReport.capability(), insideReport.dialectId(),
                            insideReport.databaseVersion(), insideReport.databaseMajorVersion(),
                            InspectionStatus.INCOMPLETE, insideReport.findings(), driftErrors, false);
                    return new MigrationOutcome(
                            target, definition.capability(), List.of(), List.of(), List.of(), driftedReport, false);
                }

                // 3. Recompute migration plan inside the lock.
                MigrationPlan plan = SchemaPlanner.plan(definition, insideReport, policy);
                for (PlannedStep step : plan.steps()) {
                    if (step.disposition() == PlannedStepDisposition.SKIP_ALREADY_SATISFIED) {
                        skippedStepIds.add(step.step().id());
                    }
                }
                if (!plan.hasExecutableSteps()) {
                    return new MigrationOutcome(
                            target, definition.capability(), List.of(), skippedStepIds, List.of(), insideReport, false);
                }

                // 4. Guard against ambiguous partial legacy state (e.g. half of V001 tables missing).
                List<String> ambiguityErrors = detectPartialStepAmbiguity(plan, insideReport);
                if (!ambiguityErrors.isEmpty()) {
                    var ambiguousReport = new SchemaReport(
                            insideReport.target(), insideReport.capability(), insideReport.dialectId(),
                            insideReport.databaseVersion(), insideReport.databaseMajorVersion(),
                            InspectionStatus.INCOMPLETE, insideReport.findings(), ambiguityErrors, false);
                    return new MigrationOutcome(
                            target, definition.capability(), List.of(), skippedStepIds, List.of(), ambiguousReport, false);
                }

                // 5. Ensure history table and record provable baseline entries for already-satisfied prior steps.
                try (Connection historyConn = dataSource.getConnection()) {
                    historyConn.setAutoCommit(true);
                    JdbcSchemaHistory.ensureTable(historyConn, target, dialectId);
                    for (PlannedStep planned : plan.steps()) {
                        if (planned.disposition() == PlannedStepDisposition.SKIP_ALREADY_SATISFIED
                                && !priorHistory.containsKey(planned.step().id())) {
                            var scriptOpt = planned.step().scriptFor(dialectId);
                            JdbcSchemaHistory.record(
                                    historyConn, target, dialectId, definition.capability(),
                                    planned.step().version(), planned.step().id(), targetScope,
                                    scriptOpt.map(DialectScript::resourcePath).orElse(null),
                                    scriptOpt.map(DialectScript::sha256).orElse(null),
                                    "BASELINE", 0L,
                                    "Verified physically satisfied prior to authorized migration.");
                        }
                    }
                }

                // 6. Execute each authorized step independently and verify its postconditions.
                var failedSet = new HashSet<String>();
                var executionErrors = new ArrayList<String>();
                SchemaReport latestReport = insideReport;

                for (PlannedStep planned : plan.executableSteps()) {
                    MigrationStep step = planned.step();
                    if (step.dependsOn().stream().anyMatch(failedSet::contains)) {
                        failedStepIds.add(step.id());
                        failedSet.add(step.id());
                        continue;
                    }

                    // Re-check postconditions against latestReport in case an earlier full-create step
                    // already satisfied this step (e.g. V001 create_workflow.sql also created V002 indexes).
                    if (allPostconditionsSatisfied(step, latestReport)) {
                        skippedStepIds.add(step.id());
                        continue;
                    }

                    DialectScript script = Objects.requireNonNull(planned.selectedScript());
                    long startNanos = System.nanoTime();
                    mutationStarted = true;
                    try {
                        stepHook.beforeStep(step);
                        String rawSql = SqlScriptResources.loadAndVerify(script, classLoader);
                        String renderedSql = SqlScriptResources.renderForPrefix(rawSql, target.tablePrefix());
                        List<String> statements = SqlScriptResources.splitStatements(renderedSql);

                        executeStatements(target, dialectId, script, statements);
                        stepHook.afterStepStatements(step);

                        latestReport = inspector.inspect(dataSource, target, definition);
                        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
                        if (allPostconditionsSatisfied(step, latestReport)) {
                            recordHistory(target, dialectId, definition.capability(), step, targetScope,
                                    script, "SUCCEEDED", elapsedMs, "Postconditions verified.");
                            executedStepIds.add(step.id());
                        } else {
                            String reason = "Step " + step.id()
                                    + " completed without SQL error, but postconditions are still unsatisfied.";
                            recordHistory(target, dialectId, definition.capability(), step, targetScope,
                                    script, "FAILED", elapsedMs, reason);
                            failedStepIds.add(step.id());
                            failedSet.add(step.id());
                            executionErrors.add(reason);
                            break;
                        }
                    } catch (Throwable failure) {
                        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
                        String sanitized = sanitize(failure);
                        tryRecordFailure(target, dialectId, definition.capability(), step, targetScope,
                                script, elapsedMs, sanitized);
                        failedStepIds.add(step.id());
                        failedSet.add(step.id());
                        executionErrors.add("Migration step " + step.id() + " failed: " + sanitized);
                        if (failure instanceof Error err) {
                            throw err;
                        }
                        break;
                    }
                }

                // 7. Always perform a fresh final read-only re-inspection.
                SchemaReport finalReport = inspector.inspect(dataSource, target, definition);
                if (!executionErrors.isEmpty()) {
                    var combinedErrors = new ArrayList<>(finalReport.errors());
                    combinedErrors.addAll(executionErrors);
                    finalReport = new SchemaReport(
                            finalReport.target(), finalReport.capability(), finalReport.dialectId(),
                            finalReport.databaseVersion(), finalReport.databaseMajorVersion(),
                            finalReport.inspectionStatus(), finalReport.findings(), combinedErrors,
                            finalReport.inspectionStatus() == InspectionStatus.INCOMPLETE);
                }
                return new MigrationOutcome(
                        target, definition.capability(), executedStepIds, skippedStepIds, failedStepIds,
                        finalReport, false);
            }
        } catch (SQLException | RuntimeException failure) {
            String sanitized = sanitize(failure);
            SchemaReport recheck = inspector.inspect(dataSource, target, definition);
            SchemaReport errorReport = mutationStarted
                    ? recheck.withMutationUnknownOutcome("Schema migration aborted after mutation started: " + sanitized)
                    : new SchemaReport(
                            recheck.target(), recheck.capability(), recheck.dialectId(),
                            recheck.databaseVersion(), recheck.databaseMajorVersion(),
                            InspectionStatus.INCOMPLETE, recheck.findings(),
                            appendError(recheck.errors(), "Schema migration failed: " + sanitized), false);
            return new MigrationOutcome(
                    target, definition.capability(), executedStepIds, skippedStepIds, failedStepIds,
                    errorReport, false);
        }
    }

    private void executeStatements(SchemaTarget target,
                                   String dialectId,
                                   DialectScript script,
                                   List<String> statements) throws SQLException {
        try (Connection execConn = dataSource.getConnection()) {
            scopeSession(execConn, target, dialectId);
            boolean transactional = script.transactional();
            execConn.setAutoCommit(!transactional);
            try {
                int timeoutSec = Math.max(1, (int) Math.min(Integer.MAX_VALUE, statementTimeout.toSeconds()));
                for (String sql : statements) {
                    try (Statement st = execConn.createStatement()) {
                        st.setQueryTimeout(timeoutSec);
                        st.execute(sql);
                    }
                }
                if (transactional) {
                    execConn.commit();
                }
            } catch (Throwable failure) {
                if (transactional) {
                    try {
                        execConn.rollback();
                    } catch (Throwable rollbackFailure) {
                        failure.addSuppressed(rollbackFailure);
                    }
                }
                throw failure;
            }
        }
    }

    private static void scopeSession(Connection conn, SchemaTarget target, String dialectId) throws SQLException {
        if ("postgresql".equals(dialectId) && target.schema() != null) {
            String quoted = SqlScriptResources.quoteIdentifier(target.schema(), dialectId);
            try (Statement st = conn.createStatement()) {
                st.execute("SET search_path TO " + quoted);
            }
        } else if ("mysql".equals(dialectId)) {
            String db = target.catalog() != null ? target.catalog() : target.schema();
            if (db != null) {
                String quoted = SqlScriptResources.quoteIdentifier(db, dialectId);
                try (Statement st = conn.createStatement()) {
                    st.execute("USE " + quoted);
                }
            }
        }
    }

    private static List<String> detectDrift(SchemaDefinition definition,
                                            SchemaReport report,
                                            Map<String, JdbcSchemaHistory.HistoryRecord> priorHistory,
                                            String dialectId) {
        var errors = new ArrayList<String>();
        for (MigrationStep step : definition.steps()) {
            var history = priorHistory.get(step.id());
            if (history == null) {
                continue;
            }
            var scriptOpt = step.scriptFor(dialectId);
            if (scriptOpt.isPresent() && history.checksum() != null
                    && !history.checksum().equals(scriptOpt.get().sha256())) {
                errors.add("Script checksum drift for recorded step '" + step.id() + "': history has "
                        + history.checksum() + " but packaged script has " + scriptOpt.get().sha256()
                        + ". Manual investigation required.");
            }
            for (String reqId : step.satisfiesRequirementIds()) {
                var findingOpt = report.finding(reqId);
                if (findingOpt.isPresent() && findingOpt.get().status() != RequirementStatus.SATISFIED) {
                    errors.add("Schema drift for recorded step '" + step.id() + "': history marks it "
                            + history.status() + " but requirement '" + reqId + "' is physically "
                            + findingOpt.get().status() + ". Manual investigation required.");
                }
            }
        }
        return errors;
    }

    private static List<String> detectPartialStepAmbiguity(MigrationPlan plan, SchemaReport report) {
        var errors = new ArrayList<String>();
        for (PlannedStep planned : plan.executableSteps()) {
            MigrationStep step = planned.step();
            if (step.satisfiesRequirementIds().size() <= 1) {
                continue;
            }
            long satisfied = 0;
            long missing = 0;
            for (String reqId : step.satisfiesRequirementIds()) {
                var f = report.finding(reqId);
                if (f.isPresent()) {
                    if (f.get().status() == RequirementStatus.SATISFIED) satisfied++;
                    else if (f.get().status() == RequirementStatus.MISSING) missing++;
                }
            }
            if (satisfied > 0 && missing > 0) {
                errors.add("Ambiguous partial schema state for step '" + step.id() + "' (" + satisfied
                        + " satisfied, " + missing + " missing). Refusing to replay full creation step automatically; "
                        + "reconcile manually.");
            }
        }
        return errors;
    }

    private static boolean allPostconditionsSatisfied(MigrationStep step, SchemaReport report) {
        for (String reqId : step.satisfiesRequirementIds()) {
            RequirementFinding finding = report.finding(reqId).orElse(null);
            if (finding == null || finding.status() != RequirementStatus.SATISFIED) {
                return false;
            }
        }
        return true;
    }

    private void recordHistory(SchemaTarget target,
                               String dialectId,
                               String capability,
                               MigrationStep step,
                               String targetScope,
                               DialectScript script,
                               String status,
                               long elapsedMs,
                               String detail) throws SQLException {
        try (Connection historyConn = dataSource.getConnection()) {
            historyConn.setAutoCommit(true);
            JdbcSchemaHistory.record(
                    historyConn, target, dialectId, capability, step.version(), step.id(), targetScope,
                    script.resourcePath(), script.sha256(), status, elapsedMs, detail);
        }
    }

    private void tryRecordFailure(SchemaTarget target,
                                  String dialectId,
                                  String capability,
                                  MigrationStep step,
                                  String targetScope,
                                  DialectScript script,
                                  long elapsedMs,
                                  String detail) {
        try {
            recordHistory(target, dialectId, capability, step, targetScope, script, "FAILED", elapsedMs, detail);
        } catch (SQLException ignored) {
            // Preserve the primary migration failure.
        }
    }

    private static List<String> appendError(List<String> existing, String error) {
        var next = new ArrayList<>(existing);
        next.add(error);
        return next;
    }

    private static String sanitize(Throwable failure) {
        String msg = failure.getMessage();
        if (msg == null || msg.isBlank()) {
            return failure.getClass().getSimpleName();
        }
        return msg.replaceAll("jdbc:[^\\s,;]+", "jdbc:<redacted>")
                .replaceAll("(?i)(password|passwd|pwd|secret|token)\\s*=\\s*[^\\s,;]+", "$1=<redacted>");
    }

    /// Package-private test hook for simulating interruptions and concurrency races deterministically.
    interface StepHook {
        StepHook NOOP = new StepHook() {};

        default void beforeStep(MigrationStep step) throws SQLException {
        }

        default void afterStepStatements(MigrationStep step) throws SQLException {
        }
    }
}
