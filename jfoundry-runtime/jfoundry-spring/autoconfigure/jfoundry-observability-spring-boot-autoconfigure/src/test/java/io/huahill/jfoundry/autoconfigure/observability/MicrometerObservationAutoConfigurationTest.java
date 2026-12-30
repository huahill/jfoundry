package io.huahill.jfoundry.autoconfigure.observability;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.huahill.jfoundry.application.lock.LockExecutor;
import io.huahill.jfoundry.application.lock.LockKey;
import io.huahill.jfoundry.application.lock.LockOptions;
import io.huahill.jfoundry.application.outbox.OutboxAppendRequest;
import io.huahill.jfoundry.application.outbox.OutboxRecorder;
import io.huahill.jfoundry.infrastructure.observability.spring.JdbcObservationDataSource;
import io.huahill.jfoundry.infrastructure.observability.spring.MicrometerJFoundryObservability;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.aop.support.AopUtils;
import org.springframework.test.util.AopTestUtils;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static org.assertj.core.api.Assertions.assertThat;

class MicrometerObservationAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    AopAutoConfiguration.class,
                    MicrometerObservationAutoConfiguration.class));

    @Test
    void observesFrameworkOperationOnItsOriginalSpringBean() {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);

        contextRunner
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(TestOutboxRecorder.class, TestOutboxRecorder::new)
                .run(context -> {
                    assertThat(context).hasBean("jfoundryMicrometerObservationAdvisor");
                    assertThat(AopUtils.isAopProxy(context.getBean(TestOutboxRecorder.class))).isTrue();
                    context.getBean(OutboxRecorder.class).append(OutboxAppendRequest.of(
                            "event-secret", "orders.secret", null, "order-confirmed", new Object(), Instant.EPOCH));

                    TestOutboxRecorder target = AopTestUtils.getUltimateTargetObject(
                            context.getBean(TestOutboxRecorder.class));
                    assertThat(target.appendCount).isEqualTo(1);
                    assertThat(completed.contexts).singleElement().satisfies(observation -> {
                        assertThat(observation.getName()).isEqualTo("jfoundry.outbox.persist");
                        assertThat(observation.getLowCardinalityKeyValue("jfoundry.outcome").getValue())
                                .isEqualTo("success");
                    });
                });
    }

    @Test
    void backsOffWhenNoFrameworkOperationBeanExists() {
        contextRunner
                .withBean(ObservationRegistry.class, ObservationRegistry::create)
                .run(context -> assertThat(context).doesNotHaveBean("jfoundryMicrometerObservationAdvisor"));
    }

    @Test
    void backsOffWhenActuatorDoesNotProvideAnObservationRegistry() {
        contextRunner
                .withBean(TestOutboxRecorder.class, TestOutboxRecorder::new)
                .run(context -> {
                    assertThat(context).doesNotHaveBean(MicrometerJFoundryObservability.class);
                    assertThat(context).doesNotHaveBean("jfoundryMicrometerObservationAdvisor");
                });
    }

    @Test
    void recordsSuccessForLockCallbacksThatReturnBusinessEnums() throws Exception {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);

        contextRunner
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(TestLockExecutor.class, TestLockExecutor::new)
                .run(context -> {
                    LockExecutor executor = context.getBean(LockExecutor.class);
                    assertThat(executor.execute(new LockKey("orders", "lock-secret"), LockOptions.defaults(),
                            () -> BusinessOutcome.APPROVED)).isEqualTo(BusinessOutcome.APPROVED);
                    assertThat(completed.contexts).singleElement().satisfies(observation ->
                            assertThat(observation.getLowCardinalityKeyValue("jfoundry.outcome").getValue())
                                    .isEqualTo("success"));
                });
    }

    @Test
    void doesNotObserveAnAlreadyMicrometerObservedOperationTwice() {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);
        OutboxRecorder recorder = new MicrometerJFoundryObservability(registry).observe(new TestOutboxRecorder());

        contextRunner
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(OutboxRecorder.class, () -> recorder)
                .run(context -> {
                    context.getBean(OutboxRecorder.class).append(OutboxAppendRequest.of(
                            "event-secret", "orders.secret", null, "order-confirmed", new Object(), Instant.EPOCH));
                    assertThat(completed.contexts).singleElement();
                });
    }

    @Test
    void observesWorkflowStoreAndProvidesWorkflowObservationBean() {
        ObservationRegistry registry = ObservationRegistry.create();
        CompletedObservations completed = new CompletedObservations();
        registry.observationConfig().observationHandler(completed);

        contextRunner
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(TestWorkflowStore.class, TestWorkflowStore::new)
                .run(context -> {
                    assertThat(context).hasBean("jfoundryMicrometerObservationAdvisor");
                    assertThat(context).hasSingleBean(io.huahill.jfoundry.application.workflow.WorkflowObservation.class);
                    assertThat(AopUtils.isAopProxy(context.getBean(TestWorkflowStore.class))).isTrue();
                    context.getBean(io.huahill.jfoundry.application.workflow.WorkflowStore.class)
                            .candidates(Instant.EPOCH, "", 10);
                    context.getBean(io.huahill.jfoundry.application.workflow.WorkflowObservation.class)
                            .observeTask("order.fulfill", "t1", "step.one", "", () -> "done");
                    assertThat(completed.contexts).extracting(Observation.Context::getName)
                            .containsExactly("jfoundry.workflow.store.candidates", "jfoundry.workflow.task.execute");
                });
    }

    @Test
    void wrapsDataSourceForJdbcObservationByDefaultAndHonorsDisableProperty() {
        ObservationRegistry registry = ObservationRegistry.create();
        TestDataSource raw = new TestDataSource();

        contextRunner
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(DataSource.class, () -> raw)
                .run(context -> {
                    DataSource bean = context.getBean(DataSource.class);
                    assertThat(bean).isInstanceOf(JdbcObservationDataSource.class);
                    assertThat(((JdbcObservationDataSource) bean).target()).isSameAs(raw);
                });

        contextRunner
                .withPropertyValues("jfoundry.observability.jdbc.enabled=false")
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(DataSource.class, () -> raw)
                .run(context -> {
                    assertThat(context).doesNotHaveBean("jfoundryJdbcObservationDataSourcePostProcessor");
                    assertThat(context.getBean(DataSource.class)).isSameAs(raw);
                });
    }

    @Test
    void doesNotDoubleWrapAnAlreadyObservedDataSource() {
        ObservationRegistry registry = ObservationRegistry.create();
        JdbcObservationDataSource alreadyWrapped = new JdbcObservationDataSource(new TestDataSource(), registry);

        contextRunner
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(DataSource.class, () -> alreadyWrapped)
                .run(context -> assertThat(context.getBean(DataSource.class)).isSameAs(alreadyWrapped));
    }

    static class TestDataSource implements DataSource {
        @Override
        public Connection getConnection() { return null; }
        @Override
        public Connection getConnection(String username, String password) { return null; }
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
        public boolean isWrapperFor(Class<?> iface) { return iface.isInstance(this); }
    }

    @Test
    void doesNotFailWithCglibWhenTargetImplementationIsFinal() {
        ObservationRegistry registry = ObservationRegistry.create();
        FinalWorkflowStore store = new FinalWorkflowStore();

        contextRunner
                .withPropertyValues("spring.aop.proxy-target-class=true")
                .withBean(ObservationRegistry.class, () -> registry)
                .withBean(FinalWorkflowStore.class, () -> store)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(FinalWorkflowStore.class)).isSameAs(store);
                });
    }

    static final class FinalWorkflowStore extends TestWorkflowStore {
    }

    static class TestWorkflowStore implements io.huahill.jfoundry.application.workflow.WorkflowStore {
        @Override
        public java.util.Optional<io.huahill.jfoundry.application.workflow.WorkflowSnapshot> find(String id) {
            return java.util.Optional.empty();
        }

        @Override
        public java.util.Optional<io.huahill.jfoundry.application.workflow.WorkflowSnapshot> lock(String id) {
            return java.util.Optional.empty();
        }

        @Override
        public List<String> candidates(Instant now, String after, int limit) {
            return List.of();
        }

        @Override
        public void insert(io.huahill.jfoundry.application.workflow.WorkflowSnapshot snapshot) {}

        @Override
        public void update(io.huahill.jfoundry.application.workflow.WorkflowSnapshot snapshot) {}
    }

    static class TestOutboxRecorder implements OutboxRecorder {

        private int appendCount;

        @Override
        public void append(OutboxAppendRequest request) {
            appendCount++;
        }
    }

    static class TestLockExecutor implements LockExecutor {

        @Override
        public <T> T execute(LockKey key, LockOptions options,
                             io.huahill.jfoundry.application.lock.LockCallback<T> callback) throws Exception {
            return callback.execute();
        }
    }

    enum BusinessOutcome {
        APPROVED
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
