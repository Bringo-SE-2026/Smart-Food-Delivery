package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationTest {
    private NotificationRepository inbox;
    private User customer;
    private Order order;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        NotificationRepository.resetSharedStorage();
        inbox = new NotificationRepository(true);
        customer = new User("Nana", "pass", Role.Customer);
        order = new Order(71, customer, new Restaurant(1, "Kitchen", true),
                List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 1)), 20, 3, "Nablus");
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        NotificationRepository.resetSharedStorage();
    }

    private List<Notification> messages() {
        return inbox.findForRecipient("customer:nana");
    }

    @Test
    void statusAndDriverAssignmentCreateSeparateNotifications() {
        CustomerNotifier notifier = new CustomerNotifier(inbox);
        notifier.update(order);
        order.setOrderStatus(OrderStatus.CONFIRMED);
        notifier.update(order);
        order.setDriver(new Driver(4, "Adam", 3, 5));
        notifier.update(order);
        List<Notification> events = messages();
        assertEquals(3, events.size());
        var byId = events.stream().collect(java.util.stream.Collectors.toMap(
                Notification::id, java.util.function.Function.identity()));
        String prefix = "customer:nana/71/";
        assertEquals(java.util.Set.of(prefix + "PENDING/none", prefix + "CONFIRMED/none",
                prefix + "CONFIRMED/4"), byId.keySet());
        for (Notification event : events) {
            assertEquals("customer:nana", event.recipient());
            assertEquals(71, event.orderId());
        }
        assertEquals("Order #71 is now PENDING.", byId.get(prefix + "PENDING/none").message());
        assertEquals("Order #71 is now CONFIRMED.", byId.get(prefix + "CONFIRMED/none").message());
        assertEquals("Order #71 is now CONFIRMED. Driver: Adam.",
                byId.get(prefix + "CONFIRMED/4").message());
    }

}
