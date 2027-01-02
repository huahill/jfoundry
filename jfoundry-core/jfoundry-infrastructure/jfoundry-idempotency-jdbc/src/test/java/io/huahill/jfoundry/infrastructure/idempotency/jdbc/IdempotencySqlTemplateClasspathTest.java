package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencySqlTemplateClasspathTest {

    @Test
    void shipsMysqlAndPostgresqlSchemaTemplatesWithUniqueScopeAndKeyConstraint() throws IOException {
        for (String path : new String[]{
                "jfoundry/sql/idempotency/mysql/create_idempotency_record.sql",
                "jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql"
        }) {
            try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertThat(stream).as(path).isNotNull();
                String sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                assertThat(sql)
                        .contains("CREATE TABLE jfoundry_idempotency_record")
                        .contains("UNIQUE (scope, idempotency_key)");
            }
        }
    }
}
