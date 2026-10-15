package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class OrderTypesTest {
    private User customer;
    private Restaurant restaurant;

    @BeforeEach
    void setUp() {
        customer = new User("Noor", "pass", Role.Customer);
        restaurant = new Restaurant(1, "Orgada", true);
    }

    @Test
    void testStandardOrderCreation() {
        StandardOrder standardOrder = new StandardOrder(101, customer, restaurant,
                Collections.emptyList(), 30.0, 4.0, "Nablus");

        StandardOrder emptyOrder = new StandardOrder();
        assertEquals(30.0, standardOrder.getTotalPrice());
        assertEquals(30.0, standardOrder.getFinalPrice());
        assertEquals(OrderStatus.PENDING, standardOrder.getOrderStatus());
    }


    @Test
    void testExpressOrderAddsExpressFee() {
        ExpressOrder expressOrder = new ExpressOrder(102, customer, restaurant,
                Collections.emptyList(), 30.0, 4.0, "Nablus");

        ExpressOrder emptyOrder = new ExpressOrder();

        assertEquals(30.0, expressOrder.getTotalPrice());
        assertEquals(5.0, expressOrder.getExpressFee());
        assertEquals(35.0, expressOrder.getFinalPrice());
    }

    @Test
    void testScheduledOrderWithFutureTimeSuccess() {
        LocalDateTime futureTime = LocalDateTime.now().plusHours(3);

        ScheduledOrder scheduledOrder = new ScheduledOrder(103, customer, restaurant,
                Collections.emptyList(), 30.0, 4.0, "Nablus", futureTime);

        ScheduledOrder emptyOrder = new ScheduledOrder();

        assertEquals(futureTime, scheduledOrder.getScheduledDeliveryTime());
        assertEquals(OrderStatus.PENDING, scheduledOrder.getOrderStatus());
    }

    @Test
    void testScheduledOrderWithPastOrNullTimeThrowsException() {
        LocalDateTime pastTime = LocalDateTime.now().minusHours(2);
        assertThrows(IllegalArgumentException.class, () ->
                new ScheduledOrder(104, customer, restaurant, Collections.emptyList(),
                        30.0, 4.0, "Nablus", pastTime));

        assertThrows(IllegalArgumentException.class, () ->
                new ScheduledOrder(105, customer, restaurant, Collections.emptyList(),
                        30.0, 4.0, "Nablus", null));
    }
}
