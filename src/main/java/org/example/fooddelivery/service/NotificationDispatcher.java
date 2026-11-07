package org.example.fooddelivery.service;

import org.example.fooddelivery.persistence.NotificationOutbox;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.logging.Level;
import java.util.logging.Logger;

/** One bounded batch per tick; row backoff is stored in the outbox, not in caller-thread sleeps. */
public final class NotificationDispatcher implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(NotificationDispatcher.class.getName());
    private final NotificationOutbox outbox;
    private final ScheduledExecutorService scheduler;
    private final int batchSize;
    private ScheduledFuture<?> task;
    private volatile boolean closed;

    public NotificationDispatcher(NotificationOutbox outbox, ScheduledExecutorService scheduler, int batchSize) {
        this.outbox = Objects.requireNonNull(outbox);
        this.scheduler = Objects.requireNonNull(scheduler);
        if (batchSize <= 0 || batchSize > 1000) throw new IllegalArgumentException("Invalid notification batch size");
        this.batchSize = batchSize;
    }

    public static NotificationDispatcher startApplicationWorker() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(work -> {
            Thread thread = new Thread(work, "bringo-notification-outbox");
            thread.setDaemon(true);
            return thread;
        });
        NotificationDispatcher dispatcher = new NotificationDispatcher(NotificationOutbox.shared(), scheduler, 32);
        dispatcher.start();
        return dispatcher;
    }

    public synchronized void start() {
        if (closed) throw new IllegalStateException("Notification dispatcher is closed");
        if (task == null) task = scheduler.scheduleWithFixedDelay(this::dispatchOnce, 0, 1, TimeUnit.SECONDS);
    }

    /** Deterministic tick hook; a failed batch must not cancel future scheduled ticks. */
    public void dispatchOnce() {
        if (closed) return;
        try { outbox.dispatchBatch(batchSize); }
        catch (RuntimeException failure) { LOGGER.log(Level.WARNING, "Notification dispatch will retry ({0})", failure.getClass().getName()); }
        try { outbox.dispatchDeliveryEmail(); }
        catch (RuntimeException failure) { LOGGER.log(Level.WARNING, "Delivery email dispatch will retry ({0})", failure.getClass().getName()); }
    }

    /** Cancels future ticks. Any running transaction may finish; no JavaFX-thread waiting. */
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        if (task != null) task.cancel(false);
        scheduler.shutdown();
    }
}
