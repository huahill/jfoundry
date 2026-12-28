package io.huahill.jfoundry.infrastructure.schema;

/// Necessity level of a framework schema requirement.
public enum RequirementNecessity {
    /// Required for correctness; startup must fail if not satisfied after final verification.
    REQUIRED,
    /// Recommended for production performance or recovery; warns by default and fails in strict mode.
    RECOMMENDED,
    /// Optional enhancement; reported as informational only.
    OPTIONAL
}
