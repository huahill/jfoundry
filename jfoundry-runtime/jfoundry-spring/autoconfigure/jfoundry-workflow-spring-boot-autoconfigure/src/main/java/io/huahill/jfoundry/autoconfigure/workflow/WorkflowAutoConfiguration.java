package io.huahill.jfoundry.autoconfigure.workflow;

import io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.event.DomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.Handlers;
import io.huahill.jfoundry.application.workflow.WorkflowEngine;
import io.huahill.jfoundry.application.workflow.WorkflowEvents;
import io.huahill.jfoundry.application.workflow.WorkflowObservation;
import io.huahill.jfoundry.application.workflow.WorkflowRuntime;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.autoconfigure.schema.SchemaStartupVerifier;
import io.huahill.jfoundry.autoconfigure.transaction.TransactionRunnerAutoConfiguration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@AutoConfiguration(after = {TransactionRunnerAutoConfiguration.class, WorkflowJdbcAutoConfiguration.class})
@ConditionalOnBean({WorkflowStore.class, TransactionRunner.class})
@EnableConfigurationProperties(WorkflowProperties.class)
public class WorkflowAutoConfiguration {
    private static final System.Logger LOG = System.getLogger(WorkflowAutoConfiguration.class.getName());

    @Bean
    @ConditionalOnMissingBean
    Handlers workflowHandlers() {
        return new Handlers();
    }

    @Bean
    @ConditionalOnMissingBean
    WorkflowEngine workflowEngine(WorkflowStore store, TransactionRunner transactions, Handlers handlers,
                                  ObjectProvider<DomainEventDispatchCoordinator> dispatchers,
                                  ObjectProvider<WorkflowRuntime> worker, ObjectProvider<Clock> clocks,
                                  ObjectProvider<WorkflowObservation> observations,
                                  WorkflowProperties properties) {
        var clock = clocks.getIfUnique(Clock::systemUTC);
        var coordinator = dispatchers.getIfAvailable(() -> new DefaultDomainEventDispatchCoordinator(List.of()));
        var events = new WorkflowEvents(coordinator, callback ->
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        callback.run();
                    }
                }), () -> worker.ifAvailable(WorkflowRuntime::wakeUp));
        return new WorkflowEngine(store, transactions, handlers, clock, properties.getLease(), events,
                observations.getIfUnique(() -> WorkflowObservation.NOOP));
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "jfoundry.workflow.worker.enabled", havingValue = "true")
    WorkflowRuntime workflowRuntime(WorkflowEngine engine, WorkflowProperties properties,
                                    ObjectProvider<SchemaStartupVerifier> schemaVerifier) {
        // Ensure framework schema verification completes before starting background polling threads.
        schemaVerifier.getIfAvailable();
        var worker = new WorkflowRuntime(engine, UUID.randomUUID().toString(),
                properties.getWorker().getCapacity(),
                failure -> LOG.log(System.Logger.Level.ERROR, "Workflow worker failed", failure));
        worker.start(properties.getWorker().getInterval());
        return worker;
    }
}
