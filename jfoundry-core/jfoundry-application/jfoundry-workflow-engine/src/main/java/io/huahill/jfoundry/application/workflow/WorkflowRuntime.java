package io.huahill.jfoundry.application.workflow;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/// A bounded local worker. Runtime adapters own start and shutdown. A supplied executor
/// remains caller-owned. Closing stops admission and drains accepted work without interrupting it.
public final class WorkflowRuntime implements AutoCloseable {
    private final WorkflowEngine engine;
    private final String worker;
    private final Semaphore slots;
    private final int capacity;
    private final Executor executor;
    private final Consumer<RuntimeException> errors;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("workflow-scan").factory());
    private final ScheduledExecutorService heartbeat = Executors.newScheduledThreadPool(2,
            Thread.ofPlatform().daemon().name("workflow-renew-", 0).factory());
    private volatile boolean closed;
    private boolean started;
    private boolean queued;

    /// Coalesce notifications. The scheduled scan remains the fallback after missed notifications.
    public synchronized void wakeUp() {
        if (!started || closed || queued) return;
        queued = true;
        timer.execute(() -> {
            synchronized (this) { queued = false; }
            tick();
        });
    }

    public WorkflowRuntime(WorkflowEngine engine, String worker, int capacity, Consumer<RuntimeException> errors) {
        this(engine, worker, capacity, runnable -> Thread.startVirtualThread(runnable), errors);
    }

    public WorkflowRuntime(WorkflowEngine engine, String worker, int capacity, Executor executor,
                           Consumer<RuntimeException> errors) {
        if (worker.isBlank() || capacity < 1) throw new IllegalArgumentException("Worker and capacity required");
        this.engine = Objects.requireNonNull(engine);
        this.worker = worker;
        this.capacity = capacity;
        this.slots = new Semaphore(capacity);
        this.executor = Objects.requireNonNull(executor);
        this.errors = Objects.requireNonNull(errors);
    }

    public synchronized void start(Duration interval) {
        if (started || closed) throw new IllegalStateException("Worker already started or stopped");
        if (interval.toMillis() <= 0) throw new IllegalArgumentException("Invalid polling interval");
        timer.scheduleWithFixedDelay(this::tick, 0, interval.toMillis(), TimeUnit.MILLISECONDS);
        started = true;
    }

    private void tick() {
        try {
            engine.recoverExpired();
            int free = slots.availablePermits();
            for (int i = 0; i < free; i++) if (!dispatch()) break;
        } catch (RuntimeException failure) {
            errors.accept(failure);
        }
    }

    public int availableCapacity() { return slots.availablePermits(); }

    public boolean dispatch() {
        if (closed || !slots.tryAcquire()) return false;
        try {
            executor.execute(() -> {
                try {
                    if (!closed) engine.dispatch(worker, this::beginHeartbeat);
                } catch (RuntimeException failure) {
                    errors.accept(failure);
                } finally {
                    slots.release();
                }
            });
            return true;
        } catch (RejectedExecutionException failure) {
            slots.release();
            errors.accept(failure);
            return false;
        }
    }

    private Runnable beginHeartbeat(WorkflowEngine.Claim claim) {
        long period = Math.max(1L, engine.leaseDuration().toMillis() / 3);
        var future = heartbeat.scheduleWithFixedDelay(() -> {
            try {
                engine.renew(claim);
            } catch (RuntimeException failure) {
                errors.accept(failure);
            }
        }, period, period, TimeUnit.MILLISECONDS);
        return () -> future.cancel(false);
    }

    @Override
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            timer.shutdown();
        }
        slots.acquireUninterruptibly(capacity);
        heartbeat.shutdown();
    }
}
