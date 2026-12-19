package io.huahill.jfoundry.application.workflow;

import org.jmolecules.event.types.DomainEvent;

import io.huahill.jfoundry.application.event.DomainEventDispatchCoordinator;

import java.util.List;
import java.util.function.Consumer;

/// Supply a runtime transaction synchronization for afterCommit. Never invoke it on rollback.
public record WorkflowEvents(DomainEventDispatchCoordinator coordinator, Consumer<Runnable> afterCommit,
                             Runnable wakeup) {
    void publish(List<? extends DomainEvent> events) {
        if (events.isEmpty()) return;
        coordinator.dispatchBeforeCommit(events);
        afterCommit.accept(() -> {
            try {
                coordinator.dispatchAfterCommit(events);
            } finally {
                wakeup.run();
            }
        });
    }
}
