package io.huahill.jfoundry.infrastructure.workflow.jpa;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import io.huahill.jfoundry.application.workflow.WorkflowEvent;
import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.domain.workflow.Task;
import io.huahill.jfoundry.domain.workflow.Workflow;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static org.junit.jupiter.api.Assertions.*;

class JpaWorkflowStoreTest {
    @Test
    void participatesInCallerOwnedTransaction() throws Exception {
        try (var factory = Persistence.createEntityManagerFactory("jfoundry-workflow-jpa-test");
             var session = factory.createEntityManager()) {
            session.getTransaction().begin();
            session.<Connection>runWithConnection(this::install);
            var store = new JdbcWorkflowStore(new JpaConnectionAccess(session), "jfoundry_");
            var step = task("one","do");
            var workflow = Workflow.submit("job", new WorkflowDefinition("job", sequence("root", step), 1));
            var snapshot = new WorkflowSnapshot(workflow, 0, Map.of("one", Task.create("task", step)),
                    Map.of(), List.of(new WorkflowEvent("job", 1, WorkflowEvent.Kind.CREATED, Instant.EPOCH, 1)));
            store.insert(snapshot);
            assertEquals(snapshot, store.lock("job").orElseThrow());
            session.getTransaction().rollback();
            session.getTransaction().begin();
            assertTrue(store.find("job").isEmpty());
            store.insert(snapshot);
            session.getTransaction().commit();
            session.getTransaction().begin();
            assertEquals(snapshot, store.find("job").orElseThrow());
            session.getTransaction().rollback();
        }
    }

    private void install(Connection connection) throws Exception {
        try (var in = getClass().getResourceAsStream("/jfoundry/sql/workflow/postgresql/create_workflow.sql");
             var statement = connection.createStatement()) {
            assertNotNull(in);
            var ddl = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            for (var sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql);
        }
    }
}
