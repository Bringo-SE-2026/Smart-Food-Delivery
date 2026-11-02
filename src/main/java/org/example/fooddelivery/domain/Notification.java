package org.example.fooddelivery.domain;

import java.time.Instant;

public record Notification(String id, String recipient, int orderId, String message,
                           Instant createdAt, boolean read) {
    public Notification asRead() {
        return new Notification(id, recipient, orderId, message, createdAt, true);
    }
}
