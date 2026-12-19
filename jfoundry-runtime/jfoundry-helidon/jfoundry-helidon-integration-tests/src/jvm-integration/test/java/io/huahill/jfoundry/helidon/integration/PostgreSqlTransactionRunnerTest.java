package io.huahill.jfoundry.helidon.integration;

import io.helidon.microprofile.testing.AddBean;
import io.helidon.microprofile.testing.junit5.HelidonTest;
import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import io.huahill.jfoundry.domain.workflow.WorkflowStatus;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("middleware-integration")
@HelidonTest
@AddBean(TransactionPersistenceVerifier.class)
@AddBean(PostgreSqlDataSourceProducer.class)
class PostgreSqlTransactionRunnerTest {

    @Inject
    TransactionPersistenceVerifier verifier;

    @Inject
    WorkflowEngine engine;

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
