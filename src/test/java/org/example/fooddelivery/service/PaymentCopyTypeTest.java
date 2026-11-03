package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderStorage;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentCopyTypeTest {
    private final User customer = new User("customer", "pass", Role.Customer);
    private final Restaurant restaurant = new Restaurant(1, "Kitchen", true);
    private final Driver driver = new Driver(4, "Assigned", 2, 5);

    @Test
    void validCashPaymentForEveryOrderTypePersistsACopyBeforeMutatingTheActiveOrder() {
        LocalDateTime historicalTime = LocalDateTime.of(2020, 1, 1, 12, 0);

        List<Order> types = List.of(
                StandardOrder.restoreFromDatabase(
                        100, customer, restaurant, List.of(), 50, 3, "Nablus",
                        driver, 55, false, OrderStatus.OUT_FOR_DELIVERY),
                ExpressOrder.restoreFromDatabase(
                        100, customer, restaurant, List.of(), 50, 3, "Nablus",
                        driver, 55, false, OrderStatus.OUT_FOR_DELIVERY),
                ScheduledOrder.restoreFromDatabase(
                        100, customer, restaurant, List.of(), 50, 3, "Nablus",
                        historicalTime, driver, 55, false, OrderStatus.OUT_FOR_DELIVERY)
        );

        for (Order order : types) {
            OrderStorage storage = mock(OrderStorage.class);
            when(storage.findById(100)).thenReturn(order);

            doAnswer(call -> {
                Order saved = call.getArgument(0);

                assertFalse(order.isPaid());
                assertNotSame(order, saved);
                assertEquals(order.getClass(), saved.getClass());
                assertEquals(order.getOrderID(), saved.getOrderID());
                assertTrue(saved.isPaid());
                assertEquals(OrderStatus.OUT_FOR_DELIVERY, saved.getOrderStatus());
                assertEquals(55, saved.getFinalPrice());
                assertSame(driver, saved.getDriver());
                assertEquals(order.getCreatedAt(), saved.getCreatedAt());

                if (saved instanceof ScheduledOrder scheduled) {
                    assertEquals(historicalTime, scheduled.getScheduledDeliveryTime());
                }

                return null;
            }).when(storage).saveOrder(any());

            new PaymentService(storage).processCashPayment(100, 60);

            assertTrue(order.isPaid());
            assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getOrderStatus());
            assertEquals(55, order.getFinalPrice());
            verify(storage).saveOrder(any());
        }
    }
}