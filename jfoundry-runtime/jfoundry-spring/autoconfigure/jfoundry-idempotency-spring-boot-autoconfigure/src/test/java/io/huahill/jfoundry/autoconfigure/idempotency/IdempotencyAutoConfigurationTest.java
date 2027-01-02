package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.application.idempotency.CommandFingerprint;
import io.huahill.jfoundry.application.idempotency.IdempotencyExecutor;
import io.huahill.jfoundry.application.idempotency.IdempotencyPayloadSerializer;
import io.huahill.jfoundry.application.idempotency.IdempotencyRequest;
import io.huahill.jfoundry.application.idempotency.IdempotencyStatus;
import io.huahill.jfoundry.application.idempotency.IdempotencyStore;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.infrastructure.idempotency.jdbc.JdbcIdempotencyStore;
import io.huahill.jfoundry.infrastructure.jdbc.JdbcConnectionAccess;
import io.huahill.jfoundry.infrastructure.transaction.spring.SpringTransactionRunner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindException;
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class IdempotencyAutoConfigurationTest {

    record EnvironmentSummary(String id, String displayName) {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    IdempotencyJdbcAutoConfiguration.class,
                    IdempotencyAutoConfiguration.class));

    @Test
    void requiresStoreAndTransactionRunnerAndBindsDefaults() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(IdempotencyProperties.class);
            assertThat(context).doesNotHaveBean(IdempotencyStore.class);
            assertThat(context).doesNotHaveBean(IdempotencyExecutor.class);
        });

        runner.withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class))
                .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .run(context -> {
                    assertThat(context)
                            .hasSingleBean(JdbcIdempotencyStore.class)
                            .hasSingleBean(IdempotencyPayloadSerializer.class)
                            .hasSingleBean(IdempotencyExecutor.class);
                    var props = context.getBean(IdempotencyProperties.class);
                    assertThat(context.getBean(JdbcIdempotencyStore.class).tableName())
                            .isEqualTo("jfoundry_idempotency_record");
                    assertThat(props.getDefaultLease()).isEqualTo(Duration.ofSeconds(60));
                    assertThat(props.getDefaultRetention()).isEqualTo(Duration.ofDays(7));
                });

        runner.withBean(JdbcConnectionAccess.class, () -> mock(JdbcConnectionAccess.class))
                .withBean(TransactionRunner.class, () -> mock(TransactionRunner.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withPropertyValues("jfoundry.schema.table-prefix=ci_")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(JdbcIdempotencyStore.class).tablePrefix()).isEqualTo("ci_");
                    assertThat(context.getBean(JdbcIdempotencyStore.class).tableName())
                            .isEqualTo("ci_idempotency_record");
                });
    }

    @Test
    void failsFastOnInvalidPropertyValuesAndUnknownKeys() {
        for (String invalid : new String[]{
                "jfoundry.idempotency.default-lease=0s",
                "jfoundry.idempotency.default-lease=-1s",
                "jfoundry.idempotency.default-retention=0s",
                "jfoundry.idempotency.default-retention=-1m"
        }) {
            runner.withPropertyValues(invalid).run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(BindValidationException.class);
            });
        }

        for (String unknown : new String[]{
                "jfoundry.idempotency.table-prefix=ci_",
                "jfoundry.idempotency.lease=30s",
                "jfoundry.idempotency.retention=1d",
                "jfoundry.idempotency.table-name=ci_idempotency"
        }) {
            runner.withPropertyValues(unknown).run(context -> {
                assertThat(context).hasFailed();
                assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(UnboundConfigurationPropertiesException.class);
            });
        }
    }

    @Test
    void sharesSpringTransactionConnectionForJointCommitRollbackAndJsonReplay() throws Exception {
        String jdbcUrl = "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        var dataSource = new DriverManagerDataSource(jdbcUrl);
        var jdbcTemplate = new JdbcTemplate(dataSource);
        try (InputStream script = getClass().getResourceAsStream(
                "/jfoundry/sql/idempotency/postgresql/create_idempotency_record.sql")) {
            assertThat(script).isNotNull();
            String ddl = new String(script.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "");
            for (String sql : ddl.split(";")) {
                if (!sql.isBlank()) {
                    jdbcTemplate.execute(sql);
                }
            }
        }
        jdbcTemplate.execute("CREATE TABLE ci_env (id VARCHAR(64) PRIMARY KEY, name VARCHAR(128) NOT NULL)");

        var txManager = new DataSourceTransactionManager(dataSource);
        JdbcConnectionAccess springConnectionAccess = new JdbcConnectionAccess() {
            @Override
            public <T> T connected(java.util.function.Function<java.sql.Connection, T> action) {
                var connection = DataSourceUtils.getConnection(dataSource);
                try {
                    return action.apply(connection);
                } finally {
                    DataSourceUtils.releaseConnection(connection, dataSource);
                }
            }
        };

        runner.withBean(JdbcConnectionAccess.class, () -> springConnectionAccess)
                .withBean(TransactionRunner.class, () -> new SpringTransactionRunner(txManager))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .run(context -> {
                    var executor = context.getBean(IdempotencyExecutor.class);
                    var store = context.getBean(IdempotencyStore.class);

                    // 1. Joint commit + JSON summary replay via Jackson 3 (no Java serialization).
                    var commitReq = IdempotencyRequest.of("ci.env.update", "k-commit",
                            CommandFingerprint.sha256("e1", "prod"));
                    var first = executor.executeLocal(commitReq, EnvironmentSummary.class, () -> {
                        jdbcTemplate.update("INSERT INTO ci_env (id, name) VALUES (?, ?)", "e1", "prod");
                        return new EnvironmentSummary("e1", "prod");
                    });
                    var replay = executor.executeLocal(commitReq, EnvironmentSummary.class, () -> {
                        jdbcTemplate.update("INSERT INTO ci_env (id, name) VALUES (?, ?)", "e1-dup", "dup");
                        return new EnvironmentSummary("e1-dup", "dup");
                    });

                    assertThat(first).isEqualTo(new EnvironmentSummary("e1", "prod"));
                    assertThat(replay).isEqualTo(first);
                    assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ci_env", Integer.class))
                            .isEqualTo(1);
                    var record = store.find(commitReq.scope(), commitReq.key()).orElseThrow();
                    assertThat(record.status()).isEqualTo(IdempotencyStatus.COMPLETED);
                    assertThat(record.resultPayload()).contains("\"id\":\"e1\"").contains("\"displayName\":\"prod\"");

                    // 2. Joint rollback when business write fails.
                    var rollbackReq = IdempotencyRequest.of("ci.env.update", "k-rollback",
                            CommandFingerprint.sha256("e2", "staging"));
                    assertThatThrownBy(() -> executor.executeLocal(rollbackReq, EnvironmentSummary.class, () -> {
                        jdbcTemplate.update("INSERT INTO ci_env (id, name) VALUES (?, ?)", "e2", "staging");
                        throw new IllegalStateException("business boom");
                    })).isInstanceOf(IllegalStateException.class);

                    assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ci_env WHERE id = 'e2'", Integer.class))
                            .isZero();
                    assertThat(store.find(rollbackReq.scope(), rollbackReq.key())).isEmpty();
                });
    }

    @Test
    void shipsGeneratedSpringConfigurationMetadata() throws IOException {
        try (InputStream stream = IdempotencyAutoConfiguration.class.getClassLoader()
                .getResourceAsStream("META-INF/spring-configuration-metadata.json")) {
            assertThat(stream).as("META-INF/spring-configuration-metadata.json").isNotNull();
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(json)
                    .contains("\"name\": \"jfoundry.idempotency\"")
                    .contains("\"name\": \"jfoundry.idempotency.default-lease\"")
                    .contains("\"name\": \"jfoundry.idempotency.default-retention\"")
                    .doesNotContain("\"name\": \"jfoundry.idempotency.table-prefix\"");
        }
    }
}
