package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderStorage;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class OrderSubmissionTest {
    private User customer() { return new User("test-customer", "test-password", Role.Customer); }
    private Restaurant restaurant() {
        Restaurant r = new Restaurant(1, "Burger King", true);
        r.addMenuItem(new MenuItem(1, "Burger", 20, true));
        return r;
    }
    private List<OrderItem> items() { return List.of(new OrderItem(new MenuItem(1, "Burger", 20, true), 2)); }

    @Test
    void createsAndSavesOnceWithFinalPriceBeforeNotification() {
        AtomicInteger writes = new AtomicInteger();
        AtomicInteger notifications = new AtomicInteger();
        OrderStorage storage = new OrderStorage() {
            public int allocateOrderId() { return 100; }
            public void saveOrder(Order order) { fail("Creation must use strict insertion"); }
            public void insertOrder(Order order) {
                writes.incrementAndGet();
                assertEquals(40, order.getTotalPrice(), 0.001);
                assertEquals(45.25, order.getFinalPrice(), 0.001);
            }
            public Order findById(int id) { fail("Creation must not read an existing order"); return null; }
        };
        OrderService service = new OrderService(storage);
        service.addObserver(order -> {
            assertEquals(1, writes.get());
            assertEquals(45.25, order.getFinalPrice(), 0.001);
            notifications.incrementAndGet();
        });
        service.createOrder(customer(), restaurant(), items(), 3.5, "Nablus", new NormalPricingStrategy());
        assertEquals(1, writes.get());
        assertEquals(1, notifications.get());
    }
    @Test
    void saveFailurePropagatesWithoutSuccessNotification() {
        AtomicInteger notifications = new AtomicInteger();
        OrderService service = new OrderService(new OrderStorage() {
            public int allocateOrderId() { return 100; }
            public void saveOrder(Order order) { fail("Creation must use strict insertion"); }
            public void insertOrder(Order order) { throw new IllegalStateException("Storage unavailable"); }
            public Order findById(int id) { return null; }
        });
        service.addObserver(order -> notifications.incrementAndGet());
        assertThrows(IllegalStateException.class, () -> service.createOrder(
                customer(), restaurant(), items(), 3.5, "Nablus", new NormalPricingStrategy()));
        assertEquals(0, notifications.get());
    }
    @Test
    void pricingFailureDoesNotSave() {
        AtomicInteger writes = new AtomicInteger();
        OrderService service = new OrderService(new OrderStorage() {
            public int allocateOrderId() { return 100; }
            public void saveOrder(Order order) { fail("Creation must use strict insertion"); }
            public void insertOrder(Order order) { writes.incrementAndGet(); }
            public Order findById(int id) { return null; }
        });
        assertThrows(IllegalStateException.class, () -> service.createOrder(
                customer(), restaurant(), items(), 3.5, "Nablus", (subtotal, distance) -> {
                    throw new IllegalStateException("Pricing unavailable");
                }));
        assertEquals(0, writes.get());
    }
}
