package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderStorage;
import org.example.fooddelivery.service.strategy.PeakHourPricingStrategy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderSaveFailureRegressionTest {

    @Test
    void testFailedStatusSavePreservesActiveStatus() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        Order activeOrder = new StandardOrder(
                10, customer, restaurant, items, 40.0, 4.0, "Nablus");
        activeOrder.setFinalPrice(46.0);

        OrderStorage failingStorage = mock(OrderStorage.class);
        when(failingStorage.findById(10)).thenReturn(activeOrder);
        doThrow(new IllegalStateException("Simulated DB write failure"))
                .when(failingStorage)
                .saveOrder(any(Order.class));

        OrderService failingOrderService = new OrderService(failingStorage);

        assertThrows(IllegalStateException.class,
                () -> failingOrderService.updateOrderStatus(10, OrderStatus.CONFIRMED));
        assertEquals(OrderStatus.PENDING, activeOrder.getOrderStatus());
    }

    @Test
    void testFailedCancellationSavePreservesActiveStatus() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        Order activeOrder = new StandardOrder(
                10, customer, restaurant, items, 40.0, 4.0, "Nablus");
        activeOrder.setFinalPrice(46.0);

        OrderStorage failingStorage = mock(OrderStorage.class);
        when(failingStorage.findById(10)).thenReturn(activeOrder);
        doThrow(new IllegalStateException("Simulated DB write failure"))
                .when(failingStorage)
                .saveOrder(any(Order.class));

        OrderService failingOrderService = new OrderService(failingStorage);

        assertThrows(IllegalStateException.class,
                () -> failingOrderService.cancelOrder(10));
        assertEquals(OrderStatus.PENDING, activeOrder.getOrderStatus());
    }

    @Test
    void testFailedRepricingSavePreservesActivePrice() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        Order activeOrder = new StandardOrder(
                10, customer, restaurant, items, 40.0, 4.0, "Nablus");
        activeOrder.setFinalPrice(46.0);

        OrderStorage failingStorage = mock(OrderStorage.class);
        when(failingStorage.findById(10)).thenReturn(activeOrder);
        doThrow(new IllegalStateException("Simulated DB write failure"))
                .when(failingStorage)
                .saveOrder(any(Order.class));

        OrderService failingOrderService = new OrderService(failingStorage);

        assertThrows(IllegalStateException.class,
                () -> failingOrderService.calculateOrderTotal(
                        10, 4.0, new PeakHourPricingStrategy()));
        assertEquals(46.0, activeOrder.getFinalPrice(), 0.001);
    }

    @Test
    void testFailedCashPaymentPersistsPaidCopyWithoutMutatingActiveOrder() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));
        Order activeOrder = new StandardOrder(
                10, customer, restaurant, items, 40.0, 4.0, "Nablus");
        activeOrder.setFinalPrice(46.0);

        OrderStorage failingStorage = mock(OrderStorage.class);
        when(failingStorage.findById(10)).thenReturn(activeOrder);
        doThrow(new IllegalStateException("Simulated DB write failure"))
                .when(failingStorage)
                .saveOrder(any(Order.class));

        PaymentService failingPaymentService = new PaymentService(failingStorage);

        for (OrderStatus status : List.of(
                OrderStatus.CONFIRMED,
                OrderStatus.PREPARING,
                OrderStatus.READY,
                OrderStatus.OUT_FOR_DELIVERY)) {
            activeOrder.setOrderStatus(status);
        }

        assertThrows(IllegalStateException.class,
                () -> failingPaymentService.processCashPayment(10, 50.0));
        verify(failingStorage).saveOrder(argThat(saved -> saved.isPaid()
                && saved.getOrderStatus() == OrderStatus.OUT_FOR_DELIVERY));
        assertFalse(activeOrder.isPaid());
    }
}