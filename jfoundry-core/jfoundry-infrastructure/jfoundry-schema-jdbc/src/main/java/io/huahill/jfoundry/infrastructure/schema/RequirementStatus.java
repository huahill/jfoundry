package io.huahill.jfoundry.infrastructure.schema;

/// Physical verification status of a single {@link SchemaRequirement}.
public enum RequirementStatus {
    /// Verified present and structurally equivalent in the database.
    SATISFIED,
    /// Verified absent in the database.
    MISSING,
    /// Conflicting physical object exists (same name with different structure, invalid index, etc.).
    CONFLICT,
    /// Cannot be reliably verified (insufficient privileges, connection failure, ambiguous namespace, etc.).
    UNKNOWN
}
