package io.huahill.jfoundry.infrastructure.workflow.helidon;

import io.huahill.jfoundry.infrastructure.persistence.jpa.JpaConnectionAccess;
import io.huahill.jfoundry.infrastructure.workflow.jdbc.JdbcWorkflowStore;
import io.huahill.jfoundry.application.event.DomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.event.DefaultDomainEventDispatchCoordinator;
import io.huahill.jfoundry.application.transaction.TransactionRunner;
import io.huahill.jfoundry.application.workflow.*;
import jakarta.enterprise.context.Dependent;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;
import org.eclipse.microprofile.config.Config;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

/// CDI owns each worker. Applications opt into polling after registering their handlers.
@Dependent
public class HelidonJpaWorkflowProducer {
    @jakarta.persistence.PersistenceContext
    EntityManager manager;

    @Produces
    @Singleton
    WorkflowStore workflowStore(Config config) {
        // The Helidon JTA wrapper does not implement the JPA 3.2 connection callback.
        return new JdbcWorkflowStore(new JpaConnectionAccess(() -> (EntityManager) manager.getDelegate()),
                config.getOptionalValue("jfoundry.workflow.table-prefix", String.class)
                .orElse("jfoundry_"));
    }

    @Produces
    @Singleton
    WorkflowEngine workflowEngine(WorkflowStore store, TransactionRunner transactions, Instance<Handlers> registry,
                                  Instance<DomainEventDispatchCoordinator> coordinators,
                                  Instance<TransactionSynchronizationRegistry> synchronizations,
                                  Instance<WorkflowRuntime> workers, Config config) {
        var handlers = registry.isUnsatisfied() ? new Handlers() : registry.get();
        var lease = config.getOptionalValue("jfoundry.workflow.lease", String.class)
                .map(Duration::parse).orElse(Duration.ofMinutes(1));
        var coordinator = coordinators.isUnsatisfied()
                ? new DefaultDomainEventDispatchCoordinator(java.util.List.of()) : coordinators.get();
        var events = new WorkflowEvents(coordinator, callback ->
                synchronizations.get().registerInterposedSynchronization(new Synchronization() {
                    @Override public void beforeCompletion() {}
                    @Override public void afterCompletion(int status) {
                        if (status == Status.STATUS_COMMITTED) callback.run();
                    }
                }), () -> {
                    if (config.getOptionalValue("jfoundry.workflow.worker.enabled", Boolean.class).orElse(false)) {
                        workers.get().wakeUp();
                    }
                });
        return new WorkflowEngine(store, transactions, handlers, Clock.systemUTC(), lease, events);
    }

    @Produces
    @Singleton
    WorkflowRuntime workflowRuntime(WorkflowEngine engine, Config config) {
        var worker = new WorkflowRuntime(engine, UUID.randomUUID().toString(),
                config.getOptionalValue("jfoundry.workflow.worker.capacity", Integer.class).orElse(4),
                failure -> System.getLogger(HelidonJpaWorkflowProducer.class.getName())
                        .log(System.Logger.Level.ERROR, "Workflow worker failed", failure));
        if (config.getOptionalValue("jfoundry.workflow.worker.enabled", Boolean.class).orElse(false)) {
            worker.start(config.getOptionalValue("jfoundry.workflow.worker.interval", String.class)
                    .map(Duration::parse).orElse(Duration.ofSeconds(1)));
        }
        return worker;
    }

    void initialize(@jakarta.enterprise.event.Observes
                    @jakarta.enterprise.context.Initialized(jakarta.enterprise.context.ApplicationScoped.class)
                    Object event, Config config, Instance<WorkflowRuntime> workers) {
        if (config.getOptionalValue("jfoundry.workflow.worker.enabled", Boolean.class).orElse(false)) {
            workers.get();
        }
    }

    void shutdown(@Disposes WorkflowRuntime runtime) { runtime.close(); }
}
