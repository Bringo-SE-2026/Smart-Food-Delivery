package org.example.fooddelivery.service;

import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.OrderStorage;
import org.example.fooddelivery.service.strategy.PricingStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.example.fooddelivery.service.observer.OrderObserver;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.time.LocalDateTime;


import static org.junit.jupiter.api.Assertions.*;

public class OrderServiceTest {
    private OrderService orderService;
    private OrderRepository orderRepository;
    private User customer;
    private Restaurant restaurant;
    private MenuItem validItem;
    private MenuItem unavailableItem;

    @BeforeEach
    void setUp() {
        orderRepository = new OrderRepository();
        orderService = new OrderService(orderRepository);

        customer = new User("Raneem", "pass", Role.Customer);
        validItem = new MenuItem(1, "Pizza", 15.0, true);
        unavailableItem = new MenuItem(2, "Burger", 10.0, false);

        List<MenuItem> menu = Arrays.asList(validItem, unavailableItem);
        restaurant = new Restaurant(1, "Orgada", true);
        for (MenuItem item : menu) {
            restaurant.addMenuItem(item);
        }
    }

    @Test
    void testCreateValidOrder() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 2));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        assertNotNull(order);
        assertEquals(OrderStatus.PENDING, order.getOrderStatus());
    }

    @Test
    void testCreateEmptyOrderThrowsException() {

        List<OrderItem> emptyItems = new ArrayList<>();

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, emptyItems, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("Order cannot be empty"));
    }

    @Test
    void testCreateOrderWithUnavailableItemThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(unavailableItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("currently unavailable"));
    }

    @Test
    void testTotalPriceCalculationIsCorrect() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 2));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        assertEquals(30.0, order.getTotalPrice());
    }

    @Test
    void testCreateOrderBelowMinimumValueThrowsException() {
        MenuItem cheapItem = new MenuItem(3, "Water", 5.0, true);
        restaurant.addMenuItem(cheapItem);
        List<OrderItem> items = Arrays.asList(new OrderItem(cheapItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("below the minimum order value"));
    }

    @Test
    void testCreateOrderOutsideDeliveryRangeThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 20.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("outside the serviceable zone"));
    }

    @Test
    void testCancelPendingOrderSuccess() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        Order cancelledOrder = orderService.cancelOrder(order.getOrderID());
        assertEquals(OrderStatus.CANCELLED, cancelledOrder.getOrderStatus());
    }

    @Test
    void testCancelPreparingOrderThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        order.setOrderStatus(OrderStatus.CONFIRMED);
        order.setOrderStatus(OrderStatus.PREPARING);

        Exception exception = assertThrows(IllegalStateException.class, () -> {
            orderService.cancelOrder(order.getOrderID());
        });
        assertTrue(exception.getMessage().contains("Cannot cancel order"));
    }
    @Test
    void testObserverIsNotifiedOnOrderCreation() {
        OrderObserver mockObserver = mock(OrderObserver.class);
        orderService.addObserver(mockObserver);

        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        verify(mockObserver, times(1)).update(order);
    }

    @Test
    void testObserverIsNotifiedOnOrderCancellation() {
        OrderObserver mockObserver = mock(OrderObserver.class);
        orderService.addObserver(mockObserver);

        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        orderService.cancelOrder(order.getOrderID());

        verify(mockObserver, times(2)).update(order);
    }
    @Test
    void testCreateOrderWithNullCustomerThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(null, restaurant, items, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("Customer cannot be null"));
    }

    @Test
    void testCreateOrderWithNullRestaurantThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, null, items, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("Restaurant cannot be null"));
    }

    @Test
    void testCreateOrderWhenRestaurantIsClosedThrowsException() {
        Restaurant closedRestaurant = new Restaurant(2, "ClosedPlace", false);
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, closedRestaurant, items, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("Restaurant is currently closed"));
    }

    @Test
    void testCreateOrderWithNullItemsThrowsException() {
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, null, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("Order cannot be empty"));
    }

    @Test
    void testCreateOrderWithNullAddressThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 5.0, null);
        });
        assertTrue(exception.getMessage().contains("Invalid delivery address"));
    }

    @Test
    void testCreateOrderWithBlankAddressThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 5.0, "   ");
        });
        assertTrue(exception.getMessage().contains("Invalid delivery address"));
    }

    @Test
    void testCreateOrderWithZeroOrNegativeDistanceThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 0.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("outside the serviceable zone"));
    }

    @Test
    void testCreateOrderWithNullMenuItemThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(null, 1));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("Invalid menu item found in the order"));
    }

    @Test
    void testCreateOrderWithInvalidQuantityThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 0));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");
        });
        assertTrue(exception.getMessage().contains("Quantity must be greater than zero"));
    }

    @Test
    void testCancelNonExistentOrderThrowsException() {
        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.cancelOrder(99999);
        });
        assertTrue(exception.getMessage().contains("not found"));
    }

    @Test
    void testUpdateOrderStatusTransitions() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        assertEquals(OrderStatus.PENDING, order.getOrderStatus());

        orderService.updateOrderStatus(order.getOrderID(), OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, order.getOrderStatus());

        orderService.updateOrderStatus(order.getOrderID(), OrderStatus.PREPARING);
        assertEquals(OrderStatus.PREPARING, order.getOrderStatus());

        orderService.updateOrderStatus(order.getOrderID(), OrderStatus.READY);
        assertEquals(OrderStatus.READY, order.getOrderStatus());

        orderService.updateOrderStatus(order.getOrderID(), OrderStatus.OUT_FOR_DELIVERY);
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getOrderStatus());

        orderService.updateOrderStatus(order.getOrderID(), OrderStatus.DELIVERED);
        assertEquals(OrderStatus.DELIVERED, order.getOrderStatus());

        assertThrows(IllegalStateException.class, () ->
                orderService.updateOrderStatus(order.getOrderID(), OrderStatus.CANCELLED));
    }

    @Test
    void testInvalidStatusTransitionThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 1));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");
        assertThrows(IllegalArgumentException.class, () ->
                orderService.updateOrderStatus(order.getOrderID(), OrderStatus.READY));
    }

    @Test
    void testCalculateOrderTotal() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 2));
        Order order = orderService.createOrder(customer, restaurant, items, 5.0, "Nablus");

        org.example.fooddelivery.service.strategy.PricingStrategy strategy =
                new org.example.fooddelivery.service.strategy.NormalPricingStrategy();

        double total = orderService.calculateOrderTotal(order.getOrderID(), 5.0, strategy);
        assertEquals(37.5, total, 0.001);
    }

    @Test
    void testCreateOrderWithPricingStrategy() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 2));
        PricingStrategy strategy = (subtotal, distance) -> subtotal + distance * 2;
        Order order = orderService.createOrder(
                customer, restaurant, items, 3.5, "Nablus", strategy
        );

        assertNotNull(order);
        assertEquals(30.0, order.getTotalPrice());
        assertEquals(37.0, order.getFinalPrice(), 0.001);

        Order savedOrder = orderRepository.findById(order.getOrderID());

        assertNotNull(savedOrder);
        assertEquals(37.0, savedOrder.getFinalPrice(), 0.001);
    }

    @Test
    void testCreateOrderWithNullPricingStrategyThrowsException() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 2));

        Exception exception = assertThrows(IllegalArgumentException.class, () -> {
            orderService.createOrder(
                    customer, restaurant, items, 3.5, "Nablus", null
            );
        });

        assertTrue(exception.getMessage().contains("Pricing strategy cannot be null"));
    }
    @Test
    void testCreateExpressAndScheduledOrders() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 2));
        ExpressOrder express = orderService.createExpressOrder(customer, restaurant, items, 3.0, "Nablus");
        assertNotNull(express);
        assertTrue(express.getFinalPrice() > express.getTotalPrice());

        LocalDateTime futureTime = LocalDateTime.now().plusHours(2);
        ScheduledOrder scheduled = orderService.createScheduledOrder(customer, restaurant, items, 3.0, "Nablus", futureTime);
        assertNotNull(scheduled);
        assertEquals(futureTime, scheduled.getScheduledDeliveryTime());

        assertThrows(IllegalArgumentException.class, () ->
                orderService.createScheduledOrder(customer, restaurant, items, 3.0, "Nablus", LocalDateTime.now().minusHours(1)));
    }

    @Test
    void testCancelOrderFreesAssignedDriverAndTerminalCannotBeRepriced() {
        List<OrderItem> items = Arrays.asList(new OrderItem(validItem, 2));
        Order order = orderService.createOrder(customer, restaurant, items, 3.0, "Nablus");
        Driver driver = new Driver(1, "Adam", 3.0, 10.0);
        driver.setAvailable(false);
        order.setDriver(driver);

        orderService.cancelOrder(order.getOrderID());
        assertTrue(driver.isAvailable());

        assertThrows(IllegalStateException.class, () ->
                orderService.calculateOrderTotal(order.getOrderID(), 3.0, new NormalPricingStrategy()));
    }
}
