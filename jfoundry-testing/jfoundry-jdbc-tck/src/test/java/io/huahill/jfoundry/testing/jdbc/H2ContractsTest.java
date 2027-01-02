package io.huahill.jfoundry.testing.jdbc;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class H2ContractsTest {
    @Test
    void verifiesAnIsolatedDatabase() throws Exception {
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL";
        JdbcFixture db = () -> DriverManager.getConnection(url);
        try (var connection = db.open(); var statement = connection.createStatement()) {
            for (String path : List.of("inbox/common/create_inbox_message", "outbox/postgresql/create_outbox_message",
                    "workflow/postgresql/create_workflow")) {
                try (var stream = getClass().getResourceAsStream("/jfoundry/sql/" + path + ".sql")) {
                    assertNotNull(stream);
                    String ddl = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "");
                    for (String sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql);
                }
            }
            statement.execute("CREATE TABLE jfoundry_tck_probe (id INTEGER PRIMARY KEY)");
            db.verifyAll("h2");
        }
    }
}
