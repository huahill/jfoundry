package io.huahill.jfoundry.infrastructure.inbox.jpa;

import io.huahill.jfoundry.infrastructure.persistence.jpa.EntityManagerJpaEntityAccess;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JpaInboxClaimStrategiesTest {

    @Test
    void selectsOnlyBuiltInProducts() {
        assertThat(JpaInboxClaimStrategies.forProductName("PostgreSQL 16.4"))
                .isInstanceOf(PostgreSqlJpaInboxClaimStrategy.class);
        assertThat(JpaInboxClaimStrategies.forProductName("MySQL"))
                .isInstanceOf(MySqlJpaInboxClaimStrategy.class);
    }

    @Test
    void rejectsUnsupportedProductWithOverrideInstruction() {
        assertThatThrownBy(() -> JpaInboxClaimStrategies.forProductName("H2"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unsupported database product: H2")
                .hasMessageContaining("JpaInboxClaimStrategy");
    }

    // H2 cannot execute PostgreSQL ON CONFLICT; runtime integration tests cover real PostgreSQL/MySQL.
    @Test
    void postgresUsesNoConflictInsertAndReturnsWhetherTheRowWasInserted() {
        RecordedOperations recorded = new RecordedOperations(1);
        Instant now = Instant.parse("2026-07-16T10:15:30Z");

        boolean claimed = new PostgreSqlJpaInboxClaimStrategy()
                .tryClaim(recorded, null, "msg-1", "billing", "claim-token", now);

        assertThat(claimed).isTrue();
        assertThat(recorded.sql()).containsIgnoringCase("insert into jfoundry_inbox_message")
                .containsIgnoringCase("on conflict (consumer_name, message_id) do nothing");
        assertClaimParameters(recorded);
    }

    @Test
    void mysqlUsesNoOpDuplicateUpdateAndReturnsFalseWhenTheRowAlreadyExists() {
        RecordedOperations recorded = new RecordedOperations(0);
        Instant now = Instant.parse("2026-07-16T10:15:30Z");

        boolean claimed = new MySqlJpaInboxClaimStrategy()
                .tryClaim(recorded, null, "msg-1", "billing", "claim-token", now);

        assertThat(claimed).isFalse();
        assertThat(recorded.sql()).containsIgnoringCase("insert into jfoundry_inbox_message")
                .containsIgnoringCase("on duplicate key update id = id")
                .doesNotContainIgnoringCase("insert ignore");
        assertClaimParameters(recorded);
    }

    @Test
    void mysqlReturnsFalseWhenAffectedRowsReportOneButTheGeneratedIdWasNotInserted() {
        RecordedOperations recorded = new RecordedOperations(1);

        assertThat(new MySqlJpaInboxClaimStrategy()
                .tryClaim(recorded, null, "msg-1", "billing", "claim-token", Instant.parse("2026-07-16T10:15:30Z")))
                .isFalse();
        assertThat(recorded.lookupSql()).contains("JpaInboxMessageEntity e where e.id = :generatedId");
        assertThat(recorded.lookupId()).isEqualTo(recorded.positionalParameter(1));
    }

    @Test
    void mysqlStrategyClaimsOnceAndPropagatesInvalidRowsInMysqlMode() {
        try (EntityManagerFactory entityManagerFactory = entityManagerFactory("MySQL")) {
            EntityManager entityManager = entityManagerFactory.createEntityManager();
            try {
                entityManager.getTransaction().begin();

                MySqlJpaInboxClaimStrategy strategy = new MySqlJpaInboxClaimStrategy();
                JpaInboxClaimOperations operations =
                        new JpaInboxClaimEntityAccessOperations(new EntityManagerJpaEntityAccess(entityManager));
                assertThat(strategy.tryClaim(operations, entityManager, "msg-1", "billing", "token-1", Instant.now())).isTrue();
                assertThat(strategy.tryClaim(operations, entityManager, "msg-1", "billing", "token-2", Instant.now())).isFalse();
                assertThatThrownBy(() -> strategy.tryClaim(
                        operations, entityManager, "msg-2", "x".repeat(256), "token-3", Instant.now()))
                        .hasRootCauseInstanceOf(org.h2.jdbc.JdbcSQLDataException.class);
            } finally {
                if (entityManager.getTransaction().isActive()) {
                    entityManager.getTransaction().rollback();
                }
                entityManager.close();
            }
        }
    }

    private static void assertClaimParameters(RecordedOperations recorded) {
        // JPA positional parameters are numbered from 1.
        assertThat(recorded.positionalParameters()).hasSize(8);
        assertThat(recorded.positionalParameter(1)).isInstanceOf(String.class);
        assertThat(recorded.positionalParameter(2)).isEqualTo("msg-1");
        assertThat(recorded.positionalParameter(3)).isEqualTo("billing");
        assertThat(recorded.positionalParameter(4)).isEqualTo("PROCESSING");
        assertThat(recorded.positionalParameter(5)).isEqualTo(LocalDateTime.of(2026, 7, 16, 10, 15, 30));
        assertThat(recorded.positionalParameter(6)).isEqualTo("claim-token");
        assertThat(recorded.positionalParameter(7)).isEqualTo(LocalDateTime.of(2026, 7, 16, 10, 15, 30));
        assertThat(recorded.positionalParameter(8)).isEqualTo(LocalDateTime.of(2026, 7, 16, 10, 15, 30));
    }

    private static EntityManagerFactory entityManagerFactory(String mode) {
        return Persistence.createEntityManagerFactory("jfoundry-inbox-jpa-test", Map.of(
                "jakarta.persistence.jdbc.url", "jdbc:h2:mem:jfoundry-inbox-jpa-" + mode
                        + ";MODE=" + mode + ";DB_CLOSE_DELAY=-1"));
    }

    /// Answers one native insert with a fixed update count, and always reports the generated row
    /// as absent so the MySQL lookup path decides the claim result.
    private static final class RecordedOperations implements JpaInboxClaimOperations {

        private final int updateCount;
        private List<?> positionalParameters = List.of();
        private String sql;
        private String lookupSql;
        private Object lookupId;

        private RecordedOperations(int updateCount) {
            this.updateCount = updateCount;
        }

        @Override
        public int executeNativeUpdate(String sql, List<?> positionalParameters) {
            this.sql = sql;
            this.positionalParameters = List.copyOf(positionalParameters);
            return updateCount;
        }

        @Override
        public <T> @Nullable T single(String jpql, Class<T> resultType, String parameterName, Object parameterValue) {
            lookupSql = jpql;
            lookupId = parameterValue;
            return resultType.cast(0L);
        }

        private List<?> positionalParameters() {
            return positionalParameters;
        }

        /// JPA positional parameters are numbered from 1.
        private Object positionalParameter(int position) {
            return positionalParameters.get(position - 1);
        }

        private String sql() {
            return sql;
        }

        private String lookupSql() {
            return lookupSql;
        }

        private Object lookupId() {
            return lookupId;
        }
    }
}
