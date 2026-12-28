package io.huahill.jfoundry.infrastructure.inbox.jdbc;

import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class JdbcInboxMessageStorePrefixTest {

    @Test
    void supportsCustomTablePrefixOnH2AndRejectsInvalidPrefix() throws Exception {
        String jdbcUrl = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        try (var connection = DriverManager.getConnection(jdbcUrl);
             var statement = connection.createStatement();
             var script = getClass().getResourceAsStream("/jfoundry/sql/inbox/common/create_inbox_message.sql")) {
            assertThat(script).isNotNull();
            String ddl = new String(script.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("jfoundry_inbox_message", "tenant_a_inbox_message")
                    .replaceAll("(?m)--.*$", "");
            for (String sql : ddl.split(";")) {
                if (!sql.isBlank()) {
                    statement.execute(sql);
                }
            }

            JdbcConnectionAccess access = new JdbcConnectionAccess() {
                @Override
                public <T> T connected(java.util.function.Function<java.sql.Connection, T> action) {
                    return action.apply(connection);
                }
            };
            var store = new JdbcInboxMessageStore(access, "tenant_a_");
            assertThat(store.tablePrefix()).isEqualTo("tenant_a_");
            assertThat(store.tableName()).isEqualTo("tenant_a_inbox_message");

            var now = Instant.parse("2026-12-28T10:00:00Z");
            var claim = store.claim("msg-1", "orders", now, Duration.ofMinutes(5));
            assertThat(claim.acquired()).isTrue();
            assertThat(store.markProcessed("msg-1", "orders", claim.claimToken(), now.plusSeconds(1))).isTrue();
            assertThat(store.claim("msg-1", "orders", now.plusSeconds(2), Duration.ofMinutes(5)).acquired())
                    .isFalse();

            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new JdbcInboxMessageStore(access, "bad-prefix"));
        }
    }
}
