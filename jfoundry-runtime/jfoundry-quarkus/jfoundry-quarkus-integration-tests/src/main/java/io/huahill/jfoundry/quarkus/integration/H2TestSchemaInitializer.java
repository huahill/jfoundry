package io.huahill.jfoundry.quarkus.integration;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialectResolver;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.interceptor.Interceptor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

/// Initializes framework tables on the in-memory H2 test database before JFoundry's startup schema
/// verification runs. On PostgreSQL middleware and Native Image runs, the external test resource
/// prepares the database instead and this initializer is a no-op.
@ApplicationScoped
public class H2TestSchemaInitializer {

    private static final List<String> SCRIPTS = List.of(
            "jfoundry/sql/workflow/postgresql/create_workflow.sql",
            "jfoundry/sql/outbox/postgresql/create_outbox_message.sql",
            "jfoundry/sql/inbox/common/create_inbox_message.sql",
            "jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql"
    );

    void initH2(@Observes @Priority(Interceptor.Priority.PLATFORM_BEFORE) StartupEvent event,
                DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            String dialect = JdbcDialectResolver.defaults().resolve(connection.getMetaData()).id();
            if (!"h2".equals(dialect)) {
                return;
            }
            try (Statement statement = connection.createStatement()) {
                for (String script : SCRIPTS) {
                    String raw = SqlScriptResources.loadRaw(script, getClass().getClassLoader());
                    for (String sql : SqlScriptResources.splitStatements(raw)) {
                        String idempotent = sql
                                .replaceFirst("(?i)^CREATE TABLE\\s+", "CREATE TABLE IF NOT EXISTS ")
                                .replaceFirst("(?i)^CREATE INDEX\\s+", "CREATE INDEX IF NOT EXISTS ");
                        statement.execute(idempotent);
                    }
                }
            }
        } catch (Exception failure) {
            throw new IllegalStateException("Failed to initialize H2 test schema", failure);
        }
    }
}
