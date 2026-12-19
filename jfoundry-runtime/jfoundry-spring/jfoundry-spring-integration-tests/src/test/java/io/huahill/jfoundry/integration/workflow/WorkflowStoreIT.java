package io.huahill.jfoundry.integration.workflow;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import io.huahill.jfoundry.domain.workflow.*;
import io.huahill.jfoundry.infrastructure.transaction.spring.SpringTransactionRunner;
import io.huahill.jfoundry.infrastructure.persistence.mybatis.MybatisPlusConnectionAccess;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import io.huahill.jfoundry.integration.support.SqlScripts;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static io.huahill.jfoundry.domain.workflow.WorkflowDefinition.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkflowStoreIT {
    @Test
    void mysql() throws Exception {
        try (var db = new MySQLContainer("mysql:8.0")) {
            db.start();
            exercise("mysql",new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));
        }
    }

    @Test
    void postgres() throws Exception {
        try (var db = new PostgreSQLContainer("postgres:16-alpine")) {
            db.start();
            exercise("postgresql",new DriverManagerDataSource(db.getJdbcUrl(), db.getUsername(), db.getPassword()));
        }
    }

    private void exercise(String dialect, DriverManagerDataSource db) throws Exception {
        SqlScripts.run(db,"jfoundry/sql/workflow/" + dialect + "/create_workflow.sql");
        var jdbc = new JdbcTemplate(db);
        jdbc.execute("CREATE TABLE local_effect (id INT PRIMARY KEY)");
        var config = new MybatisConfiguration();
        config.setEnvironment(new Environment("workflow",new SpringManagedTransactionFactory(),db));
        var session = new SqlSessionTemplate(new SqlSessionFactoryBuilder().build(config));
        var store = new JdbcWorkflowStore(new MybatisPlusConnectionAccess(session), "jfoundry_");
        var transactions = new SpringTransactionRunner(new DataSourceTransactionManager(db));
        var handlers = new Handlers();
        var wakeups = new AtomicInteger();
        var events = new WorkflowEvents(new DefaultDomainEventDispatchCoordinator(java.util.List.of()),
                callback -> TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        callback.run();
                    }
                }), wakeups::incrementAndGet);
        var engine = new WorkflowEngine(store, transactions, handlers, Clock.systemUTC(), Duration.ofSeconds(30), events);
        var failOnce = new AtomicInteger();
        handlers.register("local", c -> {
            jdbc.update("INSERT INTO local_effect(id) VALUES (1)");
            return failOnce.getAndIncrement() == 0 ? TaskResult.failure("BUSINESS_FAILURE") : TaskResult.success();
        });
        var local = new TaskPolicy(TaskTransactionMode.LOCAL, ReplayPolicy.FORBID_REPLAY, 1,
                Duration.ZERO, false, Duration.ZERO);
        var plan = new WorkflowDefinition("local", sequence("root",task("save","local").withPolicy(local)),1);
        assertThrows(IllegalStateException.class, () -> transactions.run(() -> {
            engine.submit(plan);
            assertEquals(0, wakeups.get());
            throw new IllegalStateException("rollback");
        }));
        assertEquals(0, wakeups.get());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM jfoundry_workflow",Integer.class));
        try (var first = new WorkflowRuntime(engine,"first",1,Runnable::run, error -> { throw error; });
             var second = new WorkflowRuntime(engine,"second",1,Runnable::run, error -> { throw error; })) {
            var id = engine.submit(plan);
            assertEquals(1, wakeups.get());
            first.dispatch();
            assertEquals(WorkflowStatus.FAILED, engine.find(id).orElseThrow().workflow().status());
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM local_effect",Integer.class));
            engine.resume(id, Map.of());
            second.dispatch();
            assertEquals(WorkflowStatus.SUCCEEDED, engine.find(id).orElseThrow().workflow().status());
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM local_effect",Integer.class));

            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var count = new AtomicInteger();
            handlers.register("remote", c -> {
                count.incrementAndGet();
                c.saveCheckpoint("committed");
                entered.countDown();
                try { assertTrue(release.await(10,TimeUnit.SECONDS)); }
                catch (InterruptedException failure) { throw new IllegalStateException(failure); }
                return TaskResult.success();
            });
            var parallel = engine.submit(new WorkflowDefinition("parallel",
                    parallel("root",task("a","remote"),task("b","remote")),1));
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var pending = pool.submit(first::dispatch);
                try {
                    assertTrue(entered.await(10,TimeUnit.SECONDS));
                    second.dispatch();
                    assertEquals(1,count.get());
                } finally {
                    release.countDown();
                }
                assertTrue(pending.get(10,TimeUnit.SECONDS));
            }
            second.dispatch();
            assertEquals(2,count.get());
            assertEquals(WorkflowStatus.SUCCEEDED, engine.find(parallel).orElseThrow().workflow().status());
        }
    }
}
