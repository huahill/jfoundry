package io.huahill.jfoundry.infrastructure.workflow.helidon;

import io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.event.DomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.Handlers;
import io.huahill.jfoundry.application.workflow.WorkflowEngine;
import io.huahill.jfoundry.application.workflow.WorkflowEvents;
import io.huahill.jfoundry.application.workflow.WorkflowRuntime;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.helidon.HelidonSchemaConfig;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;
import org.eclipse.microprofile.config.Config;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/// CDI owns each worker. Applications opt into polling after registering their handlers.
@Dependent
public class HelidonJpaWorkflowProducer {
    @PersistenceContext
    EntityManager manager;

    @Produces
    @Singleton
    JdbcWorkflowStore workflowStore(Config config) {
        HelidonWorkflowConfig.from(config);
        String tablePrefix = HelidonSchemaConfig.from(config).tablePrefix();
        // The Helidon JTA wrapper does not implement the JPA 3.2 connection callback.
        return new JdbcWorkflowStore(
                new JpaConnectionAccess(() -> (EntityManager) manager.getDelegate()),
                tablePrefix);
    }

    @Produces
    @Singleton
    WorkflowEngine workflowEngine(WorkflowStore store, TransactionRunner transactions, Instance<Handlers> registry,
                                  Instance<DomainEventDispatchCoordinator> coordinators,
                                  Instance<TransactionSynchronizationRegistry> synchronizations,
                                  Instance<WorkflowRuntime> workers, Config config) {
        var settings = HelidonWorkflowConfig.from(config);
        var handlers = registry.isUnsatisfied() ? new Handlers() : registry.get();
        var coordinator = coordinators.isUnsatisfied()
                ? new DefaultDomainEventDispatchCoordinator(List.of()) : coordinators.get();
        var events = new WorkflowEvents(coordinator, callback ->
                synchronizations.get().registerInterposedSynchronization(new Synchronization() {
                    @Override
                    public void beforeCompletion() {
                    }

                    @Override
                    public void afterCompletion(int status) {
                        if (status == Status.STATUS_COMMITTED) {
                            callback.run();
                        }
                    }
                }), () -> {
            if (settings.workerEnabled()) {
                workers.get().wakeUp();
            }
        });
        return new WorkflowEngine(store, transactions, handlers, Clock.systemUTC(), settings.lease(), events);
    }

    @Produces
    @Singleton
    WorkflowRuntime workflowRuntime(WorkflowEngine engine, Config config) {
        var settings = HelidonWorkflowConfig.from(config);
        var worker = new WorkflowRuntime(engine, UUID.randomUUID().toString(),
                settings.workerCapacity(),
                failure -> System.getLogger(HelidonJpaWorkflowProducer.class.getName())
                        .log(System.Logger.Level.ERROR, "Workflow worker failed", failure));
        if (settings.workerEnabled()) {
            worker.start(settings.workerInterval());
        }
        return worker;
    }

    void initialize(@Observes @Initialized(ApplicationScoped.class) Object event,
                    Config config,
                    Instance<WorkflowRuntime> workers) {
        var settings = HelidonWorkflowConfig.from(config);
        if (settings.workerEnabled()) {
            workers.get();
        }
    }

    void shutdown(@Disposes WorkflowRuntime runtime) {
        runtime.close();
    }
}
