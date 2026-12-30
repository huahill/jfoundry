package io.huahill.jfoundry.infrastructure.outbox.jdbc;

import io.huahill.jfoundry.infrastructure.schema.DialectScript;
import io.huahill.jfoundry.infrastructure.schema.JdbcSchemaInspector;
import io.huahill.jfoundry.infrastructure.schema.SchemaPlanner;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SchemaVerificationResult;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxSchemaContractTest {

    @Test
    void verifiesChecksumsAndInspectsPrefixedOutboxTable() throws Exception {
        var def = OutboxSchemaContract.definition();
        ClassLoader cl = getClass().getClassLoader();
        for (DialectScript script : def.fullCreateScripts().values()) {
            assertThat(SqlScriptResources.loadAndVerify(script, cl)).isNotBlank();
        }

        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (var conn = DriverManager.getConnection(url); var stmt = conn.createStatement()) {
            String raw = SqlScriptResources.loadAndVerify(def.fullCreateScriptFor("postgresql").orElseThrow(), cl);
            String rendered = SqlScriptResources.renderForPrefix(raw, "billing_");
            for (String sql : SqlScriptResources.splitStatements(rendered)) {
                stmt.execute(sql);
            }

            var report = new JdbcSchemaInspector().inspect(conn, SchemaTarget.withPrefix("billing", "billing_"), def);
            assertThat(report.isAllSatisfied()).isTrue();
            assertThat(SchemaPlanner.verify(report, SchemaPolicy.of(
                    io.huahill.jfoundry.infrastructure.schema.MigrationMode.MANUAL, true)).verdict())
                    .isEqualTo(SchemaVerificationResult.Verdict.PASS);
        }
    }
}
