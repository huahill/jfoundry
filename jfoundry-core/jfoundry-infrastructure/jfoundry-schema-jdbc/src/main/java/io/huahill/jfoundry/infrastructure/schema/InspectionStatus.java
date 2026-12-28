package io.huahill.jfoundry.infrastructure.schema;

/// Overall completeness of a read-only schema inspection pass.
public enum InspectionStatus {
    /// Every declared requirement was reliably verified against database metadata.
    INSPECTED,
    /// One or more requirements could not be verified or the inspection encountered errors.
    INCOMPLETE
}
