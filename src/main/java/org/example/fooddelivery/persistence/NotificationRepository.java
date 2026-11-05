package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Notification;

import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class NotificationRepository {
    private static final NotificationRepository SHARED = new NotificationRepository(false);
    private final boolean memoryOnly;
    private final Map<String, Notification> entries = new LinkedHashMap<>();
    private final Map<String, CopyOnWriteArrayList<Runnable>> listeners = new ConcurrentHashMap<>();

    public NotificationRepository(boolean memoryOnly) {
        this.memoryOnly = memoryOnly;
    }

    public static NotificationRepository shared() {
        return SHARED;
    }

    public static String customerRecipient(String username) {
        return "customer:" + username.trim().toLowerCase(Locale.ROOT);
    }

    private boolean usesDatabase() {
        return !memoryOnly && DatabaseConnection.isConfigured();
    }

    public void publish(String recipient, int orderId, String event, String message) {
        if (NotificationOutbox.capture(this, recipient, orderId, event, message)) return;
        Notification notification = new Notification(recipient + "/" + orderId + "/" + event,
                recipient, orderId, message, Instant.now(), false);
        if (usesDatabase()) {
            try (Connection connection = DatabaseConnection.getConnection()) {
                if (insertOnConnection(connection, notification)) changed(recipient);
            } catch (SQLException e) {
                throw new IllegalStateException("Could not save notification.", e);
            }
        } else {
            deliverInMemory(notification);
        }
    }

    /** Inserts exactly the captured values; conflicts never overwrite timestamps or read state. */
    static boolean insertOnConnection(Connection connection, Notification notification) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO notifications (notification_id, recipient, order_id, message, created_at) "
                        + "VALUES (?, ?, ?, ?, ?) ON CONFLICT (notification_id) DO NOTHING")) {
            statement.setString(1, notification.id());
            statement.setString(2, notification.recipient());
            statement.setInt(3, notification.orderId());
            statement.setString(4, notification.message());
            statement.setTimestamp(5, Timestamp.from(notification.createdAt()));
            return statement.executeUpdate() > 0;
        }
    }

    void deliverInMemory(Notification notification) {
        boolean added;
        synchronized (entries) {
            added = entries.putIfAbsent(notification.id(), notification) == null;
        }
        if (added) changed(notification.recipient());
    }

    public List<Notification> findForRecipient(String recipient) {
        if (usesDatabase()) {
            try (Connection connection = DatabaseConnection.getConnection()) {
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT notification_id, recipient, order_id, message, created_at, is_read "
                                + "FROM notifications WHERE recipient = ? "
                                + "ORDER BY created_at DESC, notification_id DESC")) {
                    statement.setString(1, recipient);
                    try (ResultSet rows = statement.executeQuery()) {
                        List<Notification> result = new ArrayList<>();
                        while (rows.next()) result.add(new Notification(rows.getString(1), rows.getString(2),
                                rows.getInt(3), rows.getString(4), rows.getTimestamp(5).toInstant(), rows.getBoolean(6)));
                        return List.copyOf(result);
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException("Could not load notifications.", e);
            }
        }
        synchronized (entries) {
            return entries.values().stream().filter(n -> n.recipient().equals(recipient))
                    .sorted(Comparator.comparing(Notification::createdAt).reversed()
                            .thenComparing(Notification::id, Comparator.reverseOrder())).toList();
        }
    }

    public void markRead(String recipient, Collection<String> ids) {
        if (ids.isEmpty()) return;
        if (usesDatabase()) {
            try (Connection connection = DatabaseConnection.getConnection()) {
                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE notifications SET is_read = TRUE WHERE recipient = ? AND notification_id = ?")) {
                    for (String id : ids) {
                        statement.setString(1, recipient);
                        statement.setString(2, id);
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
            } catch (SQLException e) {
                throw new IllegalStateException("Could not mark notifications as read.", e);
            }
        } else {
            synchronized (entries) {
                for (String id : ids) {
                    Notification n = entries.get(id);
                    if (n != null && n.recipient().equals(recipient)) entries.put(id, n.asRead());
                }
            }
        }
        changed(recipient);
    }

    public Runnable subscribe(String recipient, Runnable listener) {
        // Removing only the listener avoids losing a concurrent subscription to the same inbox.
        var inboxListeners = listeners.computeIfAbsent(recipient, key -> new CopyOnWriteArrayList<>());
        inboxListeners.add(listener);
        return () -> inboxListeners.remove(listener);
    }

    void changed(String recipient) {
        var inboxListeners = listeners.get(recipient);
        if (inboxListeners == null) return;
        for (Runnable listener : inboxListeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // A closed view must not prevent delivery to another subscriber.
            }
        }
    }

    public static void resetSharedStorage() {
        synchronized (SHARED.entries) {
            SHARED.entries.clear();
        }
    }
}
