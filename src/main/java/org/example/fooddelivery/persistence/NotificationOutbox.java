package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Notification;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.service.DeliveryMailSender;
import org.example.fooddelivery.service.observer.DurableOrderObserver;

import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Immutable notification intents. No worker is started by construction or by repository use. */
public final class NotificationOutbox {
    private record Delivery(NotificationRepository inbox, Notification notification) { }
    private record Key(NotificationRepository inbox, String id) { }
    private record Pending(Delivery delivery, int attempts, Instant availableAt) { }
    private record Capturing(Instant timestamp, List<Delivery> deliveries, List<DeliveryEmailOutbox.Email> emails) { }
    public static final class Batch {
        private final List<Delivery> deliveries;
        private final DeliveryEmailOutbox.Email email;
        private Batch(Capturing capture) {
            deliveries = List.copyOf(capture.deliveries());
            email = capture.emails() == null || capture.emails().isEmpty() ? null : capture.emails().getFirst();
        }
    }
    private static final ThreadLocal<Capturing> CAPTURE = new ThreadLocal<>();
    private static final NotificationOutbox SHARED = new NotificationOutbox(Clock.systemUTC(),
            DatabaseConnection::isConfigured, DeliveryMailSender.fromEnvironment());
    private final Clock clock;
    private final BooleanSupplier databaseMode;
    private final DeliveryEmailOutbox deliveryEmails;
    private final Map<Key, Pending> pending = new LinkedHashMap<>();
    private final Set<Key> inFlight = new HashSet<>();

    public NotificationOutbox(Clock clock, BooleanSupplier databaseMode) {
        this(clock, databaseMode, null);
    }

    public NotificationOutbox(Clock clock, BooleanSupplier databaseMode, DeliveryMailSender sender) {
        this.clock = Objects.requireNonNull(clock);
        this.deliveryEmails = new DeliveryEmailOutbox(clock, sender);
        this.databaseMode = Objects.requireNonNull(databaseMode);
    }
    public static NotificationOutbox shared() { return SHARED; }
    static NotificationOutbox isolated() {
        return new NotificationOutbox(Clock.systemUTC(), DatabaseConnection::hasCustomConnectionSupplier);
    }

    Batch prepare(Order order, List<DurableOrderObserver> observers) {
        if (CAPTURE.get() != null) throw new IllegalStateException("Nested notification capture is not supported");
        Capturing capture = new Capturing(clock.instant(), new ArrayList<>(), deliveryEmails.enabled() ? new ArrayList<>() : null);
        CAPTURE.set(capture);
        try {
            for (DurableOrderObserver observer : observers) observer.update(order);
            return new Batch(capture);
        } finally { CAPTURE.remove(); }
    }

    static boolean capture(NotificationRepository inbox, String recipient, int orderId, String event, String message) {
        Capturing capture = CAPTURE.get();
        if (capture == null) return false;
        capture.deliveries().add(new Delivery(inbox, new Notification(recipient + "/" + orderId + "/" + event,
                recipient, orderId, message, capture.timestamp(), false)));
        return true;
    }

    public static void captureDeliveryEmail(int orderId, String recipient, String subject, String body) {
        Capturing capture = CAPTURE.get();
        if (capture != null && capture.emails() != null) {
            capture.emails().add(new DeliveryEmailOutbox.Email(orderId, recipient, subject, body));
        }
    }

    void enqueueDeliveryEmail(Connection connection, Batch batch) throws SQLException {
        deliveryEmails.enqueueBeforeOrderWrite(connection, batch.email);
    }

    void enqueueDeliveryEmailInMemory(Batch batch) {
        deliveryEmails.enqueueInMemory(batch.email);
    }

    public void dispatchDeliveryEmail() {
        deliveryEmails.dispatch(databaseMode.getAsBoolean());
    }

    /** Called only by the order transaction owner, on its connection before commit. */
    void enqueue(Connection connection, Batch batch) throws SQLException {
        for (Delivery delivery : batch.deliveries) {
            Notification n = delivery.notification();
            try (PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO notification_outbox (notification_id, recipient, order_id, message, created_at, available_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (notification_id) DO NOTHING")) {
                statement.setString(1, n.id());
                statement.setString(2, n.recipient());
                statement.setInt(3, n.orderId());
                statement.setString(4, n.message());
                statement.setTimestamp(5, Timestamp.from(n.createdAt()));
                statement.setTimestamp(6, Timestamp.from(n.createdAt()));
                statement.executeUpdate();
            }
        }
    }

    /** Memory-only fast path preserves immediate inbox updates without any caller-thread JDBC. */
    void committedInMemory(Batch batch) {
        synchronized (pending) {
            for (Delivery delivery : batch.deliveries) {
                pending.putIfAbsent(new Key(delivery.inbox(), delivery.notification().id()),
                        new Pending(delivery, 0, delivery.notification().createdAt()));
            }
        }
        dispatchMemory(32);
    }

    public int dispatchBatch(int limit) {
        if (limit <= 0 || limit > 1000) throw new IllegalArgumentException("Batch size must be between 1 and 1000");
        return databaseMode.getAsBoolean() ? dispatchDatabase(limit) : dispatchMemory(limit);
    }

    static long backoffSeconds(int attempts) { return Math.min(60L, 1L << Math.min(attempts, 6)); }

    private int dispatchMemory(int limit) {
        Map<Key, Pending> due = new LinkedHashMap<>();
        synchronized (pending) {
            for (var entry : pending.entrySet()) {
                if (due.size() == limit) break;
                if (!inFlight.contains(entry.getKey()) && !entry.getValue().availableAt().isAfter(clock.instant())) {
                    due.put(entry.getKey(), entry.getValue());
                    inFlight.add(entry.getKey());
                }
            }
        }
        // Never invoke inbox listeners under an outbox lock (they may call back into services).
        for (var entry : due.entrySet()) {
            Pending work = entry.getValue();
            boolean delivered = false;
            try {
                work.delivery().inbox().deliverInMemory(work.delivery().notification());
                delivered = true;
            } catch (RuntimeException failure) {
                // Only immutable, built-in notification intents are retried, not arbitrary observers.
            } finally {
                synchronized (pending) {
                    if (delivered) pending.remove(entry.getKey(), work);
                    else pending.replace(entry.getKey(), work, new Pending(work.delivery(), Math.min(30, work.attempts() + 1),
                            clock.instant().plusSeconds(backoffSeconds(work.attempts()))));
                    inFlight.remove(entry.getKey());
                }
            }
        }
        return due.size();
    }

    private int dispatchDatabase(int limit) {
        Set<String> deliveredRecipients = new HashSet<>();
        int processed;
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connection.setAutoCommit(false);
            try {
                List<Pending> work = new ArrayList<>();
                try (PreparedStatement select = connection.prepareStatement(
                        "SELECT notification_id, recipient, order_id, message, created_at, attempts "
                                + "FROM notification_outbox WHERE available_at <= ? "
                                + "ORDER BY created_at, notification_id LIMIT ? FOR UPDATE SKIP LOCKED")) {
                    select.setTimestamp(1, Timestamp.from(clock.instant()));
                    select.setInt(2, limit);
                    try (ResultSet rows = select.executeQuery()) {
                        while (rows.next()) {
                            Notification n = new Notification(rows.getString(1), rows.getString(2), rows.getInt(3),
                                    rows.getString(4), rows.getTimestamp(5).toInstant(), false);
                            work.add(new Pending(new Delivery(NotificationRepository.shared(), n), rows.getInt(6), clock.instant()));
                        }
                    }
                }
                processed = work.size();
                for (Pending item : work) {
                    Notification n = item.delivery().notification();
                    Savepoint savepoint = connection.setSavepoint();
                    try {
                        boolean added = NotificationRepository.insertOnConnection(connection, n);
                        try (PreparedStatement ack = connection.prepareStatement(
                                "DELETE FROM notification_outbox WHERE notification_id = ?")) {
                            ack.setString(1, n.id());
                            ack.executeUpdate();
                        }
                        if (added) deliveredRecipients.add(n.recipient());
                    } catch (SQLException failure) {
                        // A failed statement aborts PostgreSQL's transaction until rollback to the savepoint.
                        connection.rollback(savepoint);
                        try (PreparedStatement retry = connection.prepareStatement(
                                "UPDATE notification_outbox SET attempts = LEAST(attempts + 1, 30), available_at = ? "
                                        + "WHERE notification_id = ?")) {
                            retry.setTimestamp(1, Timestamp.from(clock.instant().plusSeconds(backoffSeconds(item.attempts()))));
                            retry.setString(2, n.id());
                            retry.executeUpdate();
                        }
                    } finally { connection.releaseSavepoint(savepoint); }
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Could not dispatch pending notifications", failure);
        }
        for (String recipient : deliveredRecipients) NotificationRepository.shared().changed(recipient);
        return processed;
    }

    public int pendingMemoryCount() { synchronized (pending) { return pending.size(); } }
    public void clearMemory() {
        synchronized (pending) { pending.clear(); }
        deliveryEmails.clearMemory();
    }
}
