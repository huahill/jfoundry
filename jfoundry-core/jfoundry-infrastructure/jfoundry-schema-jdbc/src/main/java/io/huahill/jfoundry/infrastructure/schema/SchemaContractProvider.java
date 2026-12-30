package io.huahill.jfoundry.infrastructure.schema;

/// Implemented by framework JDBC stores (and explicitly by custom stores that opt in) to declare
/// the exact {@link SchemaDefinition} and {@link SchemaTarget} they manage.
///
/// Framework schema inspection only inspects stores that explicitly expose a contract; it never
/// guesses targets from classpath scanning or assumed table names.
public interface SchemaContractProvider {

    /// Returns the schema contract managed by this store.
    SchemaDefinition schemaDefinition();

    /// Returns the configured SQL table prefix used by this store.
    String tablePrefix();

    /// Returns the default {@link SchemaTarget} for this store.
    default SchemaTarget schemaTarget() {
        return SchemaTarget.withPrefix(schemaDefinition().capability(), tablePrefix());
    }
}
