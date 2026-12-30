package io.huahill.jfoundry.infrastructure.observability.spring;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcObservationDataSourceTest {

    @Test
    void observesSingleAndBatchPreparedStatementsWithBoundedTags() throws Exception {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);

        StubDataSource raw = new StubDataSource("MySQL");
        JdbcObservationDataSource observed = new JdbcObservationDataSource(raw, registry);

        try (Connection conn = observed.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "/* wf */ INSERT INTO `workflow_task` (id, payload) VALUES (?, 'secret-val')")) {
                ps.addBatch();
                ps.addBatch();
                ps.addBatch();
                assertThat(ps.executeBatch()).containsExactly(1, 1, 1);
            }
            try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM workflow WHERE id = 'secret-id'")) {
                ps.executeQuery();
            }
        }

        assertThat(completed.contexts).hasSize(2);
        Observation.Context batchCtx = completed.contexts.get(0);
        assertThat(batchCtx.getName()).isEqualTo(JdbcObservationDataSource.OBSERVATION_NAME);
        assertThat(batchCtx.getContextualName()).isEqualTo("JDBC BATCH INSERT workflow_task");
        assertThat(batchCtx.getLowCardinalityKeyValue("db.system").getValue()).isEqualTo("mysql");
        assertThat(batchCtx.getLowCardinalityKeyValue("db.operation").getValue()).isEqualTo("BATCH_INSERT");
        assertThat(batchCtx.getLowCardinalityKeyValue("db.sql.table").getValue()).isEqualTo("workflow_task");
        assertThat(batchCtx.getLowCardinalityKeyValue("jfoundry.outcome").getValue()).isEqualTo("success");
        assertThat(batchCtx.getHighCardinalityKeyValue("db.batch.size").getValue()).isEqualTo("3");

        Observation.Context selectCtx = completed.contexts.get(1);
        assertThat(selectCtx.getContextualName()).isEqualTo("JDBC SELECT workflow");
        assertThat(selectCtx.getLowCardinalityKeyValue("db.operation").getValue()).isEqualTo("SELECT");
        assertThat(selectCtx.getLowCardinalityKeyValue("db.sql.table").getValue()).isEqualTo("workflow");
        assertThat(completed.contexts.toString()).doesNotContain("secret-val", "secret-id");
    }

    @Test
    void skipsDuplicateObservationWhenOuterDatabaseObservationIsActive() throws Exception {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);

        JdbcObservationDataSource observed = new JdbcObservationDataSource(new StubDataSource("PostgreSQL"), registry);

        Observation outer = Observation.start("db.mybatis", registry);
        try (Observation.Scope ignored = outer.openScope();
             Connection conn = observed.getConnection();
             PreparedStatement ps = conn.prepareStatement("UPDATE workflow_stage SET status = ?")) {
            ps.executeUpdate();
        } finally {
            outer.stop();
        }

        assertThat(completed.contexts)
                .extracting(Observation.Context::getName)
                .containsExactly("db.mybatis");
    }

    @Test
    void recordsErrorOutcomeWithoutAttachingExceptionMessage() throws Exception {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);

        StubDataSource raw = new StubDataSource("H2");
        raw.failExecute = new SQLException("duplicate key password=super-secret");
        JdbcObservationDataSource observed = new JdbcObservationDataSource(raw, registry);

        try (Connection conn = observed.getConnection();
             Statement stmt = conn.createStatement()) {
            assertThatThrownBy(() -> stmt.executeUpdate("DELETE FROM workflow WHERE id = 'secret'"))
                    .isInstanceOf(SQLException.class)
                    .hasMessage("duplicate key password=super-secret");
        }

        assertThat(completed.contexts).singleElement().satisfies(ctx -> {
            assertThat(ctx.getLowCardinalityKeyValue("db.system").getValue()).isEqualTo("h2");
            assertThat(ctx.getLowCardinalityKeyValue("db.operation").getValue()).isEqualTo("DELETE");
            assertThat(ctx.getLowCardinalityKeyValue("db.sql.table").getValue()).isEqualTo("workflow");
            assertThat(ctx.getLowCardinalityKeyValue("jfoundry.outcome").getValue()).isEqualTo("error");
            assertThat(ctx.getError()).isNull();
        });
        assertThat(completed.contexts.toString()).doesNotContain("super-secret", "secret");
    }

    @Test
    void summarizesSqlWithRepeatedCommentsInLinearTime() {
        String repeatedComments = "/* a */".repeat(100) + "\n-- line comment\n  select * from workflow_event";
        JdbcObservationDataSource.SqlSummary summary = JdbcObservationDataSource.summarize(repeatedComments, false);
        assertThat(summary.operation()).isEqualTo("SELECT");
        assertThat(summary.table()).isEqualTo("workflow_event");
        assertThat(summary.contextualName()).isEqualTo("JDBC SELECT workflow_event");

        JdbcObservationDataSource.SqlSummary unclosed = JdbcObservationDataSource.summarize("/* " + "*//*".repeat(50), false);
        assertThat(unclosed.operation()).isEqualTo("SQL");
    }

    @Test
    void supportsUnwrapToUnderlyingDataSource() throws Exception {
        StubDataSource raw = new StubDataSource("MySQL");
        JdbcObservationDataSource observed = new JdbcObservationDataSource(raw, ObservationRegistry.NOOP);

        assertThat(observed.isWrapperFor(StubDataSource.class)).isTrue();
        assertThat(observed.unwrap(StubDataSource.class)).isSameAs(raw);
        assertThat(observed.unwrap(JdbcObservationDataSource.class)).isSameAs(observed);
    }

    private static final class StubDataSource implements DataSource {

        private final String productName;
        private SQLException failExecute;

        private StubDataSource(String productName) {
            this.productName = productName;
        }

        @Override
        public Connection getConnection() {
            return createConnectionProxy();
        }

        @Override
        public Connection getConnection(String username, String password) {
            return createConnectionProxy();
        }

        private Connection createConnectionProxy() {
            DatabaseMetaData metaData = (DatabaseMetaData) Proxy.newProxyInstance(
                    DatabaseMetaData.class.getClassLoader(),
                    new Class<?>[] {DatabaseMetaData.class},
                    (proxy, method, args) -> "getDatabaseProductName".equals(method.getName()) ? productName : null);

            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[] {Connection.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getMetaData" -> metaData;
                        case "prepareStatement" -> createStatementProxy(PreparedStatement.class);
                        case "createStatement" -> createStatementProxy(Statement.class);
                        case "close" -> null;
                        case "isClosed" -> false;
                        default -> null;
                    });
        }

        private Statement createStatementProxy(Class<? extends Statement> type) {
            return (Statement) Proxy.newProxyInstance(
                    type.getClassLoader(),
                    new Class<?>[] {type},
                    (proxy, method, args) -> {
                        if (failExecute != null && method.getName().startsWith("execute")) {
                            throw failExecute;
                        }
                        return switch (method.getName()) {
                            case "executeBatch" -> new int[] {1, 1, 1};
                            case "executeUpdate" -> 1;
                            case "executeQuery" -> null;
                            case "execute" -> true;
                            case "addBatch", "clearBatch", "close" -> null;
                            default -> null;
                        };
                    });
        }

        @Override
        public PrintWriter getLogWriter() { return null; }
        @Override
        public void setLogWriter(PrintWriter out) {}
        @Override
        public void setLoginTimeout(int seconds) {}
        @Override
        public int getLoginTimeout() { return 0; }
        @Override
        public Logger getParentLogger() { return Logger.getGlobal(); }
        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new SQLException("Not a wrapper for " + iface);
        }
        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return iface.isInstance(this);
        }
    }

    private static final class CompletedObservations implements ObservationHandler<Observation.Context> {

        private final List<Observation.Context> contexts = new ArrayList<>();

        @Override
        public void onStop(Observation.Context context) {
            contexts.add(context);
        }

        @Override
        public boolean supportsContext(Observation.Context context) {
            return true;
        }
    }
}
