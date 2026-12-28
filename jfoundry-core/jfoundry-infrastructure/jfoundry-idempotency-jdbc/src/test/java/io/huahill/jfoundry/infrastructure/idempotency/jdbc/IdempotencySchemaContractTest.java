package io.huahill.jfoundry.infrastructure.idempotency.jdbc;

import io.huahill.jfoundry.infrastructure.schema.DialectScript;
import io.huahill.jfoundry.infrastructure.schema.JdbcSchemaInspector;
import io.huahill.jfoundry.infrastructure.schema.MigrationMode;
import io.huahill.jfoundry.infrastructure.schema.RequirementStatus;
import io.huahill.jfoundry.infrastructure.schema.SchemaPlanner;
import io.huahill.jfoundry.infrastructure.schema.SchemaPolicy;
import io.huahill.jfoundry.infrastructure.schema.SchemaTarget;
import io.huahill.jfoundry.infrastructure.schema.SqlScriptResources;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencySchemaContractTest {

    @Test
    void verifiesChecksumsAndBlocksStartupWhenUniqueScopeKeyIsMissing() throws Exception {
        var def = IdempotencySchemaContract.definition();
        ClassLoader cl = getClass().getClassLoader();
        for (DialectScript script : def.fullCreateScripts().values()) {
            assertThat(SqlScriptResources.loadAndVerify(script, cl)).isNotBlank();
        }

        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (var conn = DriverManager.getConnection(url); var stmt = conn.createStatement()) {
            String raw = SqlScriptResources.loadAndVerify(def.fullCreateScriptFor("postgresql").orElseThrow(), cl);
            String withoutUnique = raw.replace(",\n    CONSTRAINT uk_idempotency_scope_key UNIQUE (scope, idempotency_key)", "");
            for (String sql : SqlScriptResources.splitStatements(withoutUnique)) {
                stmt.execute(sql);
            }

            var report = new JdbcSchemaInspector().inspect(conn, SchemaTarget.defaultTarget(), def);
            assertThat(report.finding(IdempotencySchemaContract.REQ_UNIQUE_SCOPE_KEY).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);

            for (MigrationMode mode : MigrationMode.values()) {
                var policy = SchemaPolicy.of(mode, false);
                assertThat(SchemaPlanner.plan(def, report, policy).executableSteps()).isEmpty();
                assertThat(SchemaPlanner.verify(report, policy).allowStartup()).isFalse();
            }
        }
    }
}
