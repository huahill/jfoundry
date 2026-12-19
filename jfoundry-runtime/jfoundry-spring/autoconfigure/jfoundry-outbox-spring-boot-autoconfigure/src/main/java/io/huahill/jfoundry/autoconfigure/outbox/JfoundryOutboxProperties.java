package io.huahill.jfoundry.autoconfigure.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

/// Outbox configuration.
///
/// Prefix: `jfoundry.outbox`.
///
/// The store uses the configured physical table directly.
@ConfigurationProperties(prefix = "jfoundry.outbox")
public class JfoundryOutboxProperties {

    /// Physical table name for framework Outbox messages. Defaults to
    /// `jfoundry_outbox_event`. When customized, business applications must create the table
    /// themselves through Flyway, Liquibase, or manual DDL. SQL templates are packaged under
    /// `jfoundry/sql/outbox/{database}/create_outbox_event.sql`; the schema must match the default
    /// outbox table.
    private String tableName = "jfoundry_outbox_event";

    public String getTableName() { return tableName; }
    public void setTableName(String tableName) { this.tableName = tableName; }
}
