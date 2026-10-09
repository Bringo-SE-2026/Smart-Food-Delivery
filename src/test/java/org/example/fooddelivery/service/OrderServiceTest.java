package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.example.fooddelivery.service.observer.OrderObserver;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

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
}
