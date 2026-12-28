package io.huahill.jfoundry.application.workflow;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final long MIN_RECOVERY_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(1);
    private final WorkflowEngine engine;
    private final String worker;
    private final Semaphore slots;
    private final int capacity;
    private final Executor executor;
    private final Consumer<RuntimeException> errors;
    private final Set<String> claiming = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("workflow-scan").factory());
    private final ScheduledExecutorService heartbeat = Executors.newScheduledThreadPool(2,
            Thread.ofPlatform().daemon().name("workflow-renew-", 0).factory());
    private volatile boolean closed;
    private boolean started;
    private boolean queued;
    private long nextRecoveryNanos;
    private String cursor = "";

    /// Coalesce notifications. The scheduled scan remains the fallback after missed notifications.
    public synchronized void wakeUp() {
        if (!started || closed || queued) return;
        queued = true;
        timer.execute(() -> {
            synchronized (this) { queued = false; }
            tick(false);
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
        timer.scheduleWithFixedDelay(() -> tick(true), 0, interval.toMillis(), TimeUnit.MILLISECONDS);
        started = true;
    }

    private void tick(boolean allowRecovery) {
        try {
            if (allowRecovery) {
                long now = System.nanoTime();
                if (now >= nextRecoveryNanos) {
                    nextRecoveryNanos = now + MIN_RECOVERY_INTERVAL_NANOS;
                    engine.recoverExpired();
                }
            }
            int free = slots.availablePermits();
            if (free <= 0) return;
            String startCursor = cursor;
            int dispatched = dispatchFromCursor(free);
            if (dispatched < free && !closed && !startCursor.isEmpty() && cursor.isEmpty()) {
                dispatchFromCursor(free - dispatched);
            }
        } catch (RuntimeException failure) {
            errors.accept(failure);
        }
    }

    private int dispatchFromCursor(int budget) {
        int pageSize = Math.max(budget, 64);
        var candidates = engine.claimableCandidates(cursor, pageSize);
        if (candidates.isEmpty()) {
            cursor = "";
            return 0;
        }
        int dispatched = 0;
        boolean exhausted = true;
        String lastVisited = cursor;
        for (var id : candidates) {
            if (dispatched >= budget || closed) {
                exhausted = false;
                break;
            }
            if (!claiming.add(id)) {
                lastVisited = id;
                continue;
            }
            if (!dispatchWorkflow(id)) {
                claiming.remove(id);
                exhausted = false;
                break;
            }
            lastVisited = id;
            dispatched++;
        }
        cursor = (exhausted && candidates.size() < pageSize) ? "" : lastVisited;
        return dispatched;
    }

    private boolean dispatchWorkflow(String id) {
        if (closed || !slots.tryAcquire()) return false;
        try {
            executor.execute(() -> {
                boolean progressed = false;
                try {
                    if (!closed) {
                        progressed = engine.dispatchWorkflow(id, worker, this::beginHeartbeat,
                                () -> claiming.remove(id));
                    } else {
                        claiming.remove(id);
                    }
                } catch (RuntimeException failure) {
                    claiming.remove(id);
                    errors.accept(failure);
                } finally {
                    slots.release();
                    if (progressed && !closed) wakeUp();
                }
            });
            return true;
        } catch (RejectedExecutionException failure) {
            slots.release();
            errors.accept(failure);
            return false;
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
