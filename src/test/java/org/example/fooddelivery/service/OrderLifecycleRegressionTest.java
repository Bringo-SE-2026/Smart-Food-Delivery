package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderLifecycleRegressionTest {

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
    void testHistoricalScheduleCanOnlyBeChangedToFutureTime() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 1));

        LocalDateTime pastTime = LocalDateTime.now().minusDays(2);
        ScheduledOrder restored = ScheduledOrder.restoreFromDatabase(
                77, customer, restaurant, items, 20.0, 3.0, "Nablus", pastTime);

        assertEquals(pastTime, restored.getScheduledDeliveryTime());

        assertThrows(IllegalArgumentException.class,
                () -> restored.setScheduledDeliveryTime(LocalDateTime.now().minusMinutes(5)));
        LocalDateTime futureTime = LocalDateTime.now().plusHours(2);
        restored.setScheduledDeliveryTime(futureTime);
        assertEquals(futureTime, restored.getScheduledDeliveryTime());
    }

    @Test
    void testOrderDefensivelyCopiesConstructorItems() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant r = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        r.addMenuItem(burger);

        List<OrderItem> mutableInput = new java.util.ArrayList<>();
        mutableInput.add(new OrderItem(burger, 2));
        Order order = new StandardOrder(500, customer, r, mutableInput, 40.0, 4.0, "Nablus");

        mutableInput.clear();
        assertEquals(1, order.getOrderItemList().size());
    }

    @Test
    void testOrderItemsViewCannotBeMutated() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant r = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        r.addMenuItem(burger);

        List<OrderItem> mutableInput = new java.util.ArrayList<>();
        mutableInput.add(new OrderItem(burger, 2));
        Order order = new StandardOrder(500, customer, r, mutableInput, 40.0, 4.0, "Nablus");
        List<OrderItem> itemsView = order.getOrderItemList();

        assertThrows(UnsupportedOperationException.class, itemsView::clear);
    }

    @Test
    void testPaidOrderCannotBeCancelled() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        PaymentService paymentService = new PaymentService(orderRepo);
        Order created = orderService.createOrder(customer, restaurant, items, 4.0, "Nablus");
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            orderService.updateOrderStatus(created.getOrderID(), status);
        }
        paymentService.processCashPayment(created.getOrderID(), created.getFinalPrice());

        assertThrows(IllegalStateException.class, () -> orderService.cancelOrder(created.getOrderID()));
    }

    @Test
    void testHistoricalPaidPendingOrderCannotBeCancelled() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        PaymentService paymentService = new PaymentService(orderRepo);
        Order created = orderService.createOrder(customer, restaurant, items, 4.0, "Nablus");
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            orderService.updateOrderStatus(created.getOrderID(), status);
        }
        paymentService.processCashPayment(created.getOrderID(), created.getFinalPrice());
        Order historicalPaidPending = StandardOrder.restoreFromDatabase(900, customer, restaurant, items,
                40, 4, "Nablus", null, created.getFinalPrice(), true, OrderStatus.PENDING);
        orderRepo.insertOrder(historicalPaidPending);

        assertEquals("Paid orders cannot be cancelled.",
                assertThrows(IllegalStateException.class, () -> orderService.cancelOrder(900)).getMessage());
    }

    @Test
    void testCancelledOrderRejectsPaymentAndMutableFields() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        PaymentService paymentService = new PaymentService(orderRepo);
        Order second = orderService.createOrder(customer, restaurant, items, 4.0, "Nablus");
        orderService.cancelOrder(second.getOrderID());

        assertThrows(IllegalStateException.class,
                () -> paymentService.processCashPayment(second.getOrderID(), second.getFinalPrice()));
        assertThrows(IllegalStateException.class, () -> second.setFinalPrice(99.0));
        assertThrows(IllegalStateException.class, () -> second.setPaid(true));
        assertThrows(IllegalStateException.class, () -> second.setDriver(new Driver(1, "D", 2.0, 5.0)));
    }

    @Test
    void testDeliveredOrderRejectsPayment() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        PaymentService paymentService = new PaymentService(orderRepo);
        Order third = orderService.createOrder(customer, restaurant, items, 4.0, "Nablus");
        third.setDriver(new Driver(1, "D", 2.0, 5.0));
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            third.setOrderStatus(status);
        }

        assertThrows(IllegalStateException.class,
                () -> paymentService.processCashPayment(third.getOrderID(), third.getFinalPrice()));
    }

    @Test
    void testDeliveredOrderRejectsStateApplication() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant r = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        r.addMenuItem(burger);

        List<OrderItem> mutableInput = new java.util.ArrayList<>();
        mutableInput.add(new OrderItem(burger, 2));
        Order order = new StandardOrder(500, customer, r, mutableInput, 40.0, 4.0, "Nablus");
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            order.setOrderStatus(status);
        }
        Order activeCopy = new StandardOrder(500, customer, r, List.of(new OrderItem(burger, 2)), 40.0, 4.0, "Nablus");

        assertThrows(IllegalStateException.class, () -> order.applyStateFrom(activeCopy));
        assertEquals(OrderStatus.DELIVERED, order.getOrderStatus());
    }
}