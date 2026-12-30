package io.huahill.jfoundry.infrastructure.schema;

/// Disposition assigned to each {@link MigrationStep} by {@link SchemaPlanner#plan}.
public enum PlannedStepDisposition {
    /// Step is missing, authorized, preconditions met, and dialect supports safe execution.
    EXECUTE,
    /// All postcondition requirements are already satisfied in the physical database.
    SKIP_ALREADY_SATISFIED,
    /// Step is missing but not authorized under the effective {@link MigrationMode}.
    DEFER_UNAUTHORIZED,
    /// One or more postcondition objects conflict with existing physical objects; requires DBA resolution.
    BLOCKED_CONFLICT,
    /// Inspection is incomplete or postcondition status is unknown; DDL execution is forbidden.
    BLOCKED_UNKNOWN,
    /// A prerequisite step is unsatisfied/blocked or the database dialect/version lacks safe DDL support.
    BLOCKED_PRECONDITION
}
