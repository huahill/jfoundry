package io.huahill.jfoundry.infrastructure.workflow.mybatis;

import io.huahill.jfoundry.infrastructure.persistence.mybatis.MybatisPlusConnectionAccess;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import io.huahill.jfoundry.application.workflow.WorkflowEvent;
import io.huahill.jfoundry.application.workflow.WorkflowSnapshot;
import io.huahill.jfoundry.domain.workflow.Task;
import io.huahill.jfoundry.domain.workflow.Workflow;
import io.huahill.jfoundry.domain.workflow.WorkflowDefinition;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static org.junit.jupiter.api.Assertions.*;

class MybatisPlusWorkflowStoreTest {
    @Test
    void participatesInCallerOwnedTransaction() throws Exception {
        var config = new MybatisConfiguration();
        var db = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:wf;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        config.setEnvironment(new Environment("test", new JdbcTransactionFactory(), db));
        var factory = new SqlSessionFactoryBuilder().build(config);
        try (var session = factory.openSession(false)) {
            install(session.getConnection());
            var store = new JdbcWorkflowStore(new MybatisPlusConnectionAccess(session), "jfoundry_");
            var step = task("one","do");
            var workflow = Workflow.submit("job", new WorkflowDefinition("job", sequence("root", step), 1));
            var snapshot = new WorkflowSnapshot(workflow, 0, Map.of("one", Task.create("task", step)),
                    Map.of(), List.of(new WorkflowEvent("job", 1, WorkflowEvent.Kind.CREATED, Instant.EPOCH, 1)));
            store.insert(snapshot);
            assertEquals(snapshot, store.lock("job").orElseThrow());
            session.rollback(true);
            assertTrue(store.find("job").isEmpty());
            store.insert(snapshot);
            session.commit(true);
            assertEquals(snapshot, store.find("job").orElseThrow());
            session.rollback(true);
        }
    }

    private void install(Connection connection) throws Exception {
        try (var in = getClass().getResourceAsStream("/jfoundry/sql/workflow/mysql/create_workflow.sql");
             var statement = connection.createStatement()) {
            assertNotNull(in);
            var ddl = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            for (var sql : ddl.split(";")) if (!sql.isBlank()) statement.execute(sql);
        }
    }
}
