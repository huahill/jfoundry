package io.huahill.jfoundry.quarkus.integration;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;

/// Starts PostgreSQL for Quarkus middleware verification and supplies the datasource configuration.
public final class PostgreSqlTestResource implements QuarkusTestResourceLifecycleManager {

    private final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17-alpine");

    @Override
    public Map<String, String> start() {
        database.start();
        try (var connection = java.sql.DriverManager.getConnection(database.getJdbcUrl(),
                     database.getUsername(), database.getPassword());
             var command = connection.createStatement()) {
            for (String path : java.util.List.of("workflow/postgresql/create_workflow.sql",
                    "inbox/common/create_inbox_message.sql", "idempotency/postgresql/create_idempotency_record.sql",
                    "outbox/postgresql/create_outbox_message.sql")) {
                try (var in = getClass().getResourceAsStream("/jfoundry/sql/" + path)) {
                    for (var sql : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "").split(";")) {
                        if (!sql.isBlank()) command.execute(sql);
                    }
                }
            }
        } catch (java.io.IOException | java.sql.SQLException failure) {
            database.stop();
            throw new IllegalStateException(failure);
        }
        return Map.of(
                "quarkus.datasource.jdbc.url", database.getJdbcUrl(),
                "quarkus.datasource.username", database.getUsername(),
                "quarkus.datasource.password", database.getPassword(),
                "quarkus.hibernate-orm.schema-management.strategy", "drop-and-create");
    }

    @Override
    public void stop() {
        database.stop();
    }
}
