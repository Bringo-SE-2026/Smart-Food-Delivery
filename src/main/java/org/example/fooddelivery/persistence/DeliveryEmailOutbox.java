package org.example.fooddelivery.persistence;

import org.example.fooddelivery.service.DeliveryMailSender;

import java.sql.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

final class DeliveryEmailOutbox {
    record Email(int orderId, String recipient, String subject, String body) { }
    private record Pending(Email email, int attempts, Instant availableAt) { }

    private final Clock clock;
    private final DeliveryMailSender sender;
    private final Map<Integer, Pending> pending = new LinkedHashMap<>();
    private final Set<Integer> sent = new HashSet<>();
    private final Set<Integer> inFlight = new HashSet<>();

    DeliveryEmailOutbox(Clock clock, DeliveryMailSender sender) {
        this.clock = clock;
        this.sender = sender;
    }

    boolean enabled() { return sender != null; }

    void enqueueBeforeOrderWrite(Connection connection, Email email) throws SQLException {
        if (email == null) return;
        try (PreparedStatement statement = connection.prepareStatement("""
                WITH eligible AS (
                    SELECT order_id FROM orders WHERE order_id = ? AND order_status = 'OUT_FOR_DELIVERY'
                        AND LOWER(TRIM(customer_username)) = LOWER(?)
                    FOR UPDATE
                )
                INSERT INTO delivery_email_outbox (order_id, recipient, subject, body, available_at)
                SELECT order_id, ?, ?, ?, ? FROM eligible WHERE TRUE ON CONFLICT (order_id) DO NOTHING
                """)) {
            statement.setInt(1, email.orderId());
            statement.setString(2, email.recipient());
            statement.setString(3, email.recipient());
            statement.setString(4, email.subject());
            statement.setString(5, email.body());
            statement.setTimestamp(6, Timestamp.from(clock.instant()));
            statement.executeUpdate();
        }
    }

    synchronized void enqueueInMemory(Email email) {
        if (email != null && !sent.contains(email.orderId())) {
            pending.putIfAbsent(email.orderId(), new Pending(email, 0, clock.instant()));
        }
    }

    void dispatch(boolean database) {
        if (!enabled()) return;
        if (database) dispatchDatabase();
        else dispatchMemory();
    }

    private void dispatchMemory() {
        Pending work;
        synchronized (this) {
            work = pending.values().stream()
                    .filter(p -> !inFlight.contains(p.email().orderId()) && !p.availableAt().isAfter(clock.instant()))
                    .findFirst().orElse(null);
            if (work == null) return;
            inFlight.add(work.email().orderId());
        }
        boolean accepted = send(work.email());
        synchronized (this) {
            int id = work.email().orderId();
            if (accepted) {
                pending.remove(id);
                sent.add(id);
            } else {
                pending.replace(id, work, new Pending(work.email(), Math.min(30, work.attempts() + 1),
                        retryAt(work)));
            }
            inFlight.remove(id);
        }
    }

    private void dispatchDatabase() {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Pending work = selectDue(connection);
                if (work != null) {
                    boolean accepted = send(work.email());
                    String sql = accepted
                            ? "UPDATE delivery_email_outbox SET sent_at = ? WHERE order_id = ?"
                            : "UPDATE delivery_email_outbox SET attempts = LEAST(attempts + 1, 30), available_at = ? WHERE order_id = ?";
                    try (PreparedStatement update = connection.prepareStatement(sql)) {
                        update.setTimestamp(1, Timestamp.from(accepted ? clock.instant() : retryAt(work)));
                        update.setInt(2, work.email().orderId());
                        if (update.executeUpdate() != 1) throw new SQLException("Email acknowledgement updated no row.");
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Could not dispatch delivery email.", failure);
        }
    }

    private Pending selectDue(Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("""
                SELECT order_id, recipient, subject, body, attempts, available_at
                FROM delivery_email_outbox WHERE sent_at IS NULL AND available_at <= ?
                ORDER BY available_at, order_id LIMIT 1 FOR UPDATE SKIP LOCKED
                """)) {
            select.setTimestamp(1, Timestamp.from(clock.instant()));
            try (ResultSet rows = select.executeQuery()) {
                if (!rows.next()) return null;
                Email email = new Email(rows.getInt(1), rows.getString(2), rows.getString(3), rows.getString(4));
                return new Pending(email, rows.getInt(5), rows.getTimestamp(6).toInstant());
            }
        }
    }

    private boolean send(Email email) {
        try {
            sender.send("order-delivered/" + email.orderId(), email.recipient(), email.subject(), email.body());
            return true;
        } catch (RuntimeException failure) {
            return false;
        }
    }

    private Instant retryAt(Pending work) {
        return clock.instant().plusSeconds(NotificationOutbox.backoffSeconds(work.attempts()));
    }

    synchronized void clearMemory() {
        pending.clear();
        sent.clear();
    }
}
