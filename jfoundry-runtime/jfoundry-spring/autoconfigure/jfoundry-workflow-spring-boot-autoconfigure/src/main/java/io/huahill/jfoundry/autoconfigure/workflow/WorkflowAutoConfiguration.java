package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.event.DomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.*;
import io.huahill.jfoundry.autoconfigure.transaction.TransactionRunnerAutoConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.*;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

@AutoConfiguration(after = {TransactionRunnerAutoConfiguration.class, WorkflowMybatisPlusAutoConfiguration.class,
        WorkflowJpaAutoConfiguration.class})
@ConditionalOnBean({WorkflowStore.class, TransactionRunner.class})
public class WorkflowAutoConfiguration {
    private static final System.Logger LOG = System.getLogger(WorkflowAutoConfiguration.class.getName());

    @Bean
    @ConditionalOnMissingBean
    Handlers workflowHandlers() { return new Handlers(); }

    @Bean
    @ConditionalOnMissingBean
    WorkflowEngine workflowEngine(WorkflowStore store, TransactionRunner transactions, Handlers handlers,
                                  ObjectProvider<DomainEventDispatchCoordinator> dispatchers,
                                  ObjectProvider<WorkflowRuntime> worker, ObjectProvider<Clock> clocks, Environment environment) {
        var lease = environment.getProperty("jfoundry.workflow.lease", Duration.class, Duration.ofSeconds(60));
        var clock = clocks.getIfUnique(Clock::systemUTC);
        var coordinator = dispatchers.getIfAvailable(() -> new DefaultDomainEventDispatchCoordinator(java.util.List.of()));
        var events = new WorkflowEvents(coordinator, callback ->
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() { callback.run(); }
                }), () -> worker.ifAvailable(WorkflowRuntime::wakeUp));
        return new WorkflowEngine(store, transactions, handlers, clock, lease, events);
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "jfoundry.workflow.worker.enabled", havingValue = "true")
    WorkflowRuntime workflowRuntime(WorkflowEngine engine, Environment environment) {
        var worker = new WorkflowRuntime(engine, UUID.randomUUID().toString(),
                environment.getProperty("jfoundry.workflow.worker.capacity", Integer.class, 4),
                failure -> LOG.log(System.Logger.Level.ERROR, "Workflow worker failed", failure));
        worker.start(environment.getProperty("jfoundry.workflow.worker.interval", Duration.class, Duration.ofSeconds(1)));
        return worker;
    }
}
