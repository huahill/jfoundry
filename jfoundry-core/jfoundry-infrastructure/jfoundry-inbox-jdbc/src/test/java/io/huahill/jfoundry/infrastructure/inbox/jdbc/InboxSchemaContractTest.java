package io.huahill.jfoundry.infrastructure.inbox.jdbc;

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

class InboxSchemaContractTest {

    @Test
    void verifiesChecksumAndBlocksStartupUnderAllModesWhenUniqueConstraintIsMissing() throws Exception {
        var def = InboxSchemaContract.definition();
        ClassLoader cl = getClass().getClassLoader();
        String raw = SqlScriptResources.loadAndVerify(def.fullCreateScriptFor("common").orElseThrow(), cl);

        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (var conn = DriverManager.getConnection(url); var stmt = conn.createStatement()) {
            // Create table WITHOUT the required unique constraint on (consumer_name, message_id).
            String withoutUnique = raw.replace(",\n    CONSTRAINT uk_inbox_consumer_message UNIQUE (consumer_name, message_id)", "");
            for (String sql : SqlScriptResources.splitStatements(withoutUnique)) {
                stmt.execute(sql);
            }

            var report = new JdbcSchemaInspector().inspect(conn, SchemaTarget.defaultTarget(), def);
            assertThat(report.finding(InboxSchemaContract.REQ_UNIQUE_CONSUMER_MESSAGE).orElseThrow().status())
                    .isEqualTo(RequirementStatus.MISSING);

            // Must refuse automatic execution and block startup under MANUAL, AUTO_SAFE, and AUTO.
            for (MigrationMode mode : MigrationMode.values()) {
                var policy = SchemaPolicy.of(mode, false);
                assertThat(SchemaPlanner.plan(def, report, policy).executableSteps()).isEmpty();
                assertThat(SchemaPlanner.verify(report, policy).allowStartup()).isFalse();
            }
        }
    }
}
