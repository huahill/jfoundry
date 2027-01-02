package io.huahill.jfoundry.autoconfigure.jpa;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import io.huahill.jfoundry.application.inbox.InboxExecutionResult;
import io.huahill.jfoundry.application.inbox.InboxMessageStore;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.application.outbox.OutboxTemplate;
import io.huahill.jfoundry.infrastructure.inbox.jdbc.JdbcInboxMessageStore;
import io.huahill.jfoundry.infrastructure.outbox.jdbc.JdbcOutboxMessageStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = JpaStoreAutoConfigurationBootTest.Application.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:jpa-store-auto-configuration;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.sql.init.schema-locations=classpath:outbox_message.sql,classpath:jfoundry/sql/inbox/common/create_inbox_message.sql",
        "spring.autoconfigure.exclude=io.huahill.jfoundry.autoconfigure.jdbc.MybatisPlusConnectionAutoConfiguration,io.huahill.jfoundry.autoconfigure.outbox.dispatcher.OutboxDispatcherAutoConfiguration"
})
class JpaStoreAutoConfigurationBootTest {

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private OutboxMessageStore outboxMessageStore;

    @Autowired
    private OutboxTemplate outboxTemplate;

    @Autowired
    private InboxMessageStore inboxMessageStore;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private InboxTemplate inboxTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanStoreTables() {
        jdbcTemplate.update("delete from jfoundry_outbox_message");
        jdbcTemplate.update("delete from jfoundry_inbox_message");
    }

    @Test
    void bootsWithTheStandardJpaFactoryAndMapsOnlyApplicationEntities() {
        assertThat(outboxMessageStore).isInstanceOf(JdbcOutboxMessageStore.class);
        assertThat(outboxTemplate).isNotNull();
        assertThat(inboxMessageStore).isInstanceOf(JdbcInboxMessageStore.class);
        assertThat(entityManagerFactory.getMetamodel().entity(JpaStoreApplicationEntity.class)).isNotNull();
        assertThat(entityManagerFactory.getMetamodel().getEntities())
                .noneMatch(type -> type.getJavaType().getName().startsWith("io.huahill.jfoundry.infrastructure."));

        transactions.executeWithoutResult(ignored -> outboxMessageStore.append(
                OutboxMessage.newPending("evt-1", "topic", null, "example.Event", "{}", Instant.now())));

        List<OutboxMessage> claimed = transactions.execute(
                ignored -> outboxMessageStore.claimDispatchable(1, "test"));
        assertThat(claimed)
                .extracting(OutboxMessage::getEventId)
                .containsExactly("evt-1");
    }

    @Test
    void persistsOutboxAndProcessesInboxMessagesThroughJpaTransactionBoundaries() {
        transactions.executeWithoutResult(ignored -> outboxMessageStore.append(
                OutboxMessage.newPending("evt-transactional", "topic", null, "example.Event", "{}", Instant.now())));

        assertThat(jdbcTemplate.queryForObject(
                "select status from jfoundry_outbox_message where event_id = ?",
                String.class,
                "evt-transactional"))
                .isEqualTo("PENDING");
        assertThat(inboxTemplate.executeOnce("inbox-transactional", "projection", () -> {}))
                .isEqualTo(InboxExecutionResult.PROCESSED);
        assertThat(jdbcTemplate.queryForObject(
                "select status from jfoundry_inbox_message where message_id = ? and consumer_name = ?",
                String.class, "inbox-transactional", "projection"))
                .isEqualTo("PROCESSED");
    }

    @Test
    void inboxAndOutboxPreserveManagedEntitiesAndRollBackWithBusinessData() {
        transactions.executeWithoutResult(tx -> {
            var entity = new JpaStoreApplicationEntity("order");
            entityManager.persist(entity);
            var now = Instant.now();
            var claim = inboxMessageStore.claim("in", "projection", now, Duration.ofMinutes(1));
            assertThat(inboxMessageStore.markProcessed("in", "projection", claim.claimToken(), now)).isTrue();
            outboxMessageStore.append(OutboxMessage.newPending("out", "topic", null, "example.Event", "{}", now));
            assertThat(entityManager.contains(entity)).isTrue();
            entityManager.flush();
            tx.setRollbackOnly();
        });
        assertThat(jdbcTemplate.queryForObject("select count(*) from jfoundry_inbox_message", Long.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from jfoundry_outbox_message", Long.class)).isZero();
        assertThat(entityManager.find(JpaStoreApplicationEntity.class, "order")).isNull();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class Application {}
}
