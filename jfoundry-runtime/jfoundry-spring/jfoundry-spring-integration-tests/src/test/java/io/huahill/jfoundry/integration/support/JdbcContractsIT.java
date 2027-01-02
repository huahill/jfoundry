package io.huahill.jfoundry.integration.support;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcDialectResolver;
import io.huahill.jfoundry.testing.jdbc.JdbcDialectContract;
import io.huahill.jfoundry.testing.jdbc.JdbcFixture;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

class JdbcContractsIT {
    @Test
    void contractsAndRoutedConnections() throws Exception {
        try (var mysql = new MySQLContainer("mysql:8.0");
             var postgres = new PostgreSQLContainer("postgres:16-alpine")) {
            mysql.start();
            postgres.start();
            var left = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            var right = new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
            JdbcDialectContract.verifyRouting(JdbcDialectResolver.defaults(),
                    left::getConnection, "mysql", right::getConnection, "postgresql");
            verify("mysql", left);
            verify("postgresql", right);
        }
    }

    private void verify(String dialect, DriverManagerDataSource dataSource) throws Exception {
        SqlScripts.run(dataSource, "jfoundry/sql/inbox/common/create_inbox_message.sql",
                "jfoundry/sql/outbox/" + dialect + "/create_outbox_message.sql",
                "jfoundry/sql/workflow/" + dialect + "/create_workflow.sql");
        JdbcFixture fixture = dataSource::getConnection;
        try (var c = fixture.open(); var statement = c.createStatement()) {
            statement.execute("CREATE TABLE jfoundry_tck_probe (id INTEGER PRIMARY KEY)");
        }
        fixture.verifyAll(dialect);
    }
}
