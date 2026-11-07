package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ObserverIsolationRegressionTest {

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @Test
    void testOrderObserverFailureDoesNotBlockHealthyObserver() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 1));
        OrderService orderService = new OrderService(OrderRepository.createIsolated());
        AtomicBoolean secondObserverCalled = new AtomicBoolean(false);
        OrderObserver failingObserver = o -> {
            throw new RuntimeException("Simulated observer failure");
        };
        OrderObserver healthyObserver = o -> secondObserverCalled.set(true);
        orderService.addObserver(failingObserver);
        orderService.addObserver(healthyObserver);

        assertDoesNotThrow(() -> orderService.createOrder(customer, restaurant, items, 3.0, "Nablus"));
        assertTrue(secondObserverCalled.get());
    }

    @Test
    void testDeliveryObserverFailureDoesNotBlockHealthyObserver() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 1));
        OrderObserver failingObserver = o -> {
            throw new RuntimeException("Simulated observer failure");
        };
        DeliveryService deliveryService = new DeliveryService(
                DriverRepository.createIsolated(), new NearestDriverStrategy());
        AtomicBoolean deliveryObserverCalled = new AtomicBoolean(false);
        deliveryService.addObserver(failingObserver);
        deliveryService.addObserver(o -> deliveryObserverCalled.set(true));
        Order orderForDriver = new Order(88, customer, restaurant, items, 20.0, 3.0, "Nablus");

        assertDoesNotThrow(() -> deliveryService.assignDriver(orderForDriver));
        assertTrue(deliveryObserverCalled.get());
    }
}