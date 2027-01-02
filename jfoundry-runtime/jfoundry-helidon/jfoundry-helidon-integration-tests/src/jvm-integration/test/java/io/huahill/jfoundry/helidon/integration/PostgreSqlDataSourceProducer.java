package io.huahill.jfoundry.helidon.integration;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Named;
import jakarta.inject.Singleton;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;

/// Provides the named JTA datasource backed by a Testcontainers PostgreSQL instance.
@ApplicationScoped
public class PostgreSqlDataSourceProducer {

    private final PostgreSQLContainer database = new PostgreSQLContainer("postgres:17-alpine");

    @Produces
    @Singleton
    @Named("jfoundry")
    DataSource dataSource() {
        database.start();
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(database.getJdbcUrl());
        dataSource.setUser(database.getUsername());
        dataSource.setPassword(database.getPassword());
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement()) {
            for (String path : java.util.List.of("workflow/postgresql/create_workflow.sql",
                    "inbox/common/create_inbox_message.sql", "idempotency/postgresql/create_idempotency_record.sql",
                    "outbox/postgresql/create_outbox_message.sql")) {
                try (var in = getClass().getResourceAsStream("/jfoundry/sql/" + path)) {
                    for (var sql : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "").split(";")) {
                        if (!sql.isBlank()) statement.execute(sql);
                    }
                }
            }
        } catch (java.io.IOException | java.sql.SQLException failure) {
            throw new IllegalStateException(failure);
        }
        return dataSource;
    }

    @PreDestroy
    void stop() {
        database.stop();
    }
}
