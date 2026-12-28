package io.huahill.jfoundry.infrastructure.schema;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class SqlScriptResourcesTest {

    @Test
    void rendersDefaultAndCustomPrefixesWithScopedIndexNames() {
        String sample = """
                CREATE TABLE jfoundry_inbox_message (
                    id VARCHAR(64) PRIMARY KEY,
                    CONSTRAINT uk_inbox_consumer_message UNIQUE (consumer_name, message_id)
                );
                CREATE INDEX idx_inbox_processed_at ON jfoundry_inbox_message (processed_at);
                """;

        assertThat(SqlScriptResources.renderForPrefix(sample, "jfoundry_")).isEqualTo(sample);

        String tenantSql = SqlScriptResources.renderForPrefix(sample, "tenant_a_");
        assertThat(tenantSql)
                .contains("CREATE TABLE tenant_a_inbox_message")
                .contains("CONSTRAINT tenant_a_uk_inbox_consumer_message")
                .contains("CREATE INDEX tenant_a_idx_inbox_processed_at ON tenant_a_inbox_message");

        String emptyPrefixSql = SqlScriptResources.renderForPrefix(sample, "");
        assertThat(emptyPrefixSql)
                .contains("CREATE TABLE inbox_message")
                .contains("CONSTRAINT uk_inbox_consumer_message")
                .contains("CREATE INDEX idx_inbox_processed_at ON inbox_message");
    }

    @Test
    void splitsStatementsIgnoringCommentsAndQuotedSemicolons() {
        String sql = """
                -- leading comment; not a split
                CREATE TABLE t1 (id VARCHAR(16) DEFAULT 'a;b');
                /* block comment ; inside */
                CREATE INDEX idx_t1 ON t1 (id);
                """;
        List<String> statements = SqlScriptResources.splitStatements(sql);
        assertThat(statements).hasSize(2);
        assertThat(statements.get(0)).contains("DEFAULT 'a;b'");
        assertThat(statements.get(1)).isEqualTo("CREATE INDEX idx_t1 ON t1 (id)");
    }

    @Test
    void quotesSafeIdentifiersAndRejectsMaliciousOnes() {
        assertThat(SqlScriptResources.quoteIdentifier("tenant_a", "postgresql")).isEqualTo("\"tenant_a\"");
        assertThat(SqlScriptResources.quoteIdentifier("tenant_a", "mysql")).isEqualTo("`tenant_a`");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> SqlScriptResources.quoteIdentifier("bad;DROP TABLE x", "postgresql"));
    }

    @Test
    void redactsJdbcUrlsAndCredentialsFromDiagnosticMessages() {
        var failure = new RuntimeException(
                "Connection failed for jdbc:postgresql://db.internal:5432/app?user=admin&password=s3cr3tValue");
        String sanitized = JdbcSchemaInspector.sanitizeMessage(failure);
        assertThat(sanitized)
                .doesNotContain("db.internal")
                .doesNotContain("s3cr3tValue")
                .contains("jdbc:<redacted>");
    }

    @Test
    void rendersTextAndJsonWithoutCredentials() {
        var req = new SchemaRequirement(
                "workflow.index.task_status_lease",
                SchemaCapabilities.WORKFLOW,
                "V002",
                RequirementNecessity.RECOMMENDED,
                SchemaObjectSpec.IndexSpec.btree("workflow_task", "jfoundry_workflow_task_status_lease",
                        List.of("task_status", "lease_until")),
                "Lease recovery index",
                "Full table scan during lease recovery",
                "step-1");
        var step = new MigrationStep(
                "step-1", SchemaCapabilities.WORKFLOW, "V002", "2.1.0",
                RequirementNecessity.RECOMMENDED, MigrationAuthorization.EXPLICIT,
                List.of(), List.of(req.id()), Map.of(), "Create index online.");
        var def = new SchemaDefinition(SchemaCapabilities.WORKFLOW, "V002", List.of(req), List.of(step), Map.of());
        var report = new SchemaReport(
                SchemaTarget.withPrefix("billing", "billing_"),
                SchemaCapabilities.WORKFLOW,
                "postgresql",
                "16.4",
                16,
                InspectionStatus.INSPECTED,
                List.of(RequirementFinding.missing(req, "missing", "v002.sql", "apply online")),
                List.of(),
                false);
        var plan = SchemaPlanner.plan(def, report, SchemaPolicy.defaults());
        var verification = SchemaPlanner.verify(report, SchemaPolicy.defaults());

        String text = SchemaReportRenderer.renderText(report, plan, verification);
        assertThat(text)
                .contains("capability=workflow")
                .contains("target=billing")
                .contains("verdict=WARN")
                .contains("workflow.index.task_status_lease");

        String json = SchemaReportRenderer.renderJson(report, plan, verification);
        assertThat(json)
                .contains("\"capability\":\"workflow\"")
                .contains("\"verdict\":\"WARN\"")
                .contains("\"missingRecommended\":1")
                .contains("\"allowStartup\":true");
    }
}
