package io.huahill.jfoundry.infrastructure.schema;

/// Automatic execution authorization tier required by an individual migration step.
public enum MigrationAuthorization {
    /// Low-risk DDL eligible under {@link MigrationMode#AUTO_SAFE} and {@link MigrationMode#AUTO}.
    SAFE,
    /// Resource-intensive or online DDL eligible only under {@link MigrationMode#AUTO}.
    EXPLICIT,
    /// Destructive, data-fixing, or DBA-only step that is never executed automatically.
    MANUAL_ONLY
}
