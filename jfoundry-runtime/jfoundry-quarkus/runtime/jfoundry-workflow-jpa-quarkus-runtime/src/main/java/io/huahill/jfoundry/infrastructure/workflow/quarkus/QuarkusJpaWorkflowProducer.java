package io.huahill.jfoundry.infrastructure.workflow.quarkus;

import io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.event.DomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.Handlers;
import io.huahill.jfoundry.application.workflow.WorkflowEngine;
import io.huahill.jfoundry.application.workflow.WorkflowEvents;
import io.huahill.jfoundry.application.workflow.WorkflowRuntime;
import io.huahill.jfoundry.application.workflow.WorkflowStore;
import io.huahill.jfoundry.infrastructure.jdbc.TablePrefix;
import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.schema.quarkus.QuarkusSchemaConfig;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/// CDI owns each worker. Applications opt into polling after registering their handlers.
@Dependent
public class QuarkusJpaWorkflowProducer {
    @Produces
    @Singleton
    JdbcWorkflowStore workflowStore(EntityManager manager,
                                    QuarkusWorkflowConfig config,
                                    QuarkusSchemaConfig schemaConfig) {
        QuarkusWorkflowConfig.validate(config);
        return new JdbcWorkflowStore(
                new JpaConnectionAccess(manager),
                TablePrefix.validate(schemaConfig.tablePrefix()));
    }

    @Produces
    @Singleton
    WorkflowEngine workflowEngine(WorkflowStore store, TransactionRunner transactions, Instance<Handlers> registry,
                                  Instance<DomainEventDispatchCoordinator> coordinators,
                                  Instance<TransactionSynchronizationRegistry> synchronizations,
                                  Instance<WorkflowRuntime> workers, QuarkusWorkflowConfig config) {
        QuarkusWorkflowConfig.validate(config);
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
            if (config.worker().enabled()) {
                workers.get().wakeUp();
            }
        });
        return new WorkflowEngine(store, transactions, handlers, Clock.systemUTC(), config.lease(), events);
    }

    @Produces
    @Singleton
    WorkflowRuntime workflowRuntime(WorkflowEngine engine, QuarkusWorkflowConfig config) {
        QuarkusWorkflowConfig.validate(config);
        var worker = new WorkflowRuntime(engine, UUID.randomUUID().toString(),
                config.worker().capacity(),
                failure -> System.getLogger(QuarkusJpaWorkflowProducer.class.getName())
                        .log(System.Logger.Level.ERROR, "Workflow worker failed", failure));
        if (config.worker().enabled()) {
            worker.start(config.worker().interval());
        }
        return worker;
    }

    void initialize(@Observes StartupEvent event,
                    QuarkusWorkflowConfig config,
                    Instance<WorkflowRuntime> workers) {
        QuarkusWorkflowConfig.validate(config);
        if (config.worker().enabled()) {
            workers.get();
        }
    }

    void shutdown(@Disposes WorkflowRuntime runtime) {
        runtime.close();
    }
}
