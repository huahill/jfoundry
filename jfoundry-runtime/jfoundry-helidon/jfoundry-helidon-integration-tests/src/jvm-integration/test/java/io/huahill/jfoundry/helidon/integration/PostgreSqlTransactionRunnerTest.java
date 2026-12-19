package io.huahill.jfoundry.helidon.integration;

import io.helidon.microprofile.testing.AddBean;
import io.helidon.microprofile.testing.junit5.HelidonTest;
import io.huahill.jfoundry.application.inbox.InboxExecutionResult;
import io.huahill.jfoundry.application.inbox.InboxTemplate;
import io.huahill.jfoundry.application.outbox.OutboxMessage;
import io.huahill.jfoundry.application.outbox.OutboxMessageStore;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Tag("middleware-integration")
@HelidonTest
@AddBean(TransactionPersistenceVerifier.class)
@AddBean(PostgreSqlDataSourceProducer.class)
class PostgreSqlTransactionRunnerTest {

    @Inject
    TransactionPersistenceVerifier verifier;

    @Inject
    WorkflowEngine engine;

    @Inject
    TransactionRunner transactions;

    @Inject
    InboxTemplate inbox;

    @Inject
    OutboxMessageStore outbox;

    @Test
    void inboxProcessingAndOutboxAppendShareTheHelidonTransaction() {
        var ids = List.of("published");
        Runnable append = () -> outbox.append(OutboxMessage.newPending(
                ids.getFirst(), "topic", null, "example.Event", "{}", Instant.now()));
        assertThrows(IllegalStateException.class, () -> inbox.executeOnce("received", "orders", () -> {
            append.run();
            throw new IllegalStateException("rollback");
        }));
        assertEquals(0, transactions.call(() -> outbox.deliveries(ids).size()));
        assertEquals(InboxExecutionResult.PROCESSED, inbox.executeOnce("received", "orders", append::run));
        assertEquals(1, transactions.call(() -> outbox.deliveries(ids).size()));
    }

    @Test
    void executesWorkflowInHelidon() {
        var id = engine.submit(new WorkflowDefinition("job",
                WorkflowDefinition.sequence("root", WorkflowDefinition.task("a", "save")), 1));
        try (var runtime = new WorkflowRuntime(engine, "test", 1, Runnable::run, failure -> { throw failure; })) {
            runtime.dispatch();
        }
        assertEquals(WorkflowStatus.SUCCEEDED, engine.find(id).orElseThrow().workflow().status());
    }

    @Test
    void commitsThroughTheHelidonTransactionRunnerToPostgreSql() throws Exception {
        assertEquals(1, verifier.persistAndCount());
    }
}
