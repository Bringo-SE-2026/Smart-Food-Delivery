package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NotificationStorageIsolationTest {
    private final User customer = new User("customer", "pass", Role.Customer);

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        OrderRepository.resetSharedStorage();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        OrderRepository.resetSharedStorage();
    }

    private Order checkout(OrderRepository orders, RestaurantRepository restaurants) {
        CustomerServices customers = new CustomerServices(restaurants, orders, new UserRepository(false),
                new DriverRepository(false));
        Restaurant restaurant = restaurants.findById(1);
        return customers.checkout(customer, new ShoppingCart.Snapshot(restaurant,
                List.of(new OrderItem(restaurant.getMenu().get(0), 2)), "isolation"), "Nablus");
    }

    @Test
    void testIndependentRepositoriesKeepInboxContentsAndReadStateIsolatedForEqualIds() {
        OrderRepository first = new OrderRepository(false);
        OrderRepository second = new OrderRepository(false);
        RestaurantRepository restaurants = new RestaurantRepository(false);

        Order a = checkout(first, restaurants);
        Order b = checkout(second, restaurants);
        List<Notification> messages = first.notifications().findForRecipient("customer:customer");
        first.notifications().markRead("customer:customer", List.of(messages.get(0).id()));

        assertEquals(a.getOrderID(), b.getOrderID());
        assertNotSame(first.notifications(), second.notifications());
        assertEquals(1, messages.size());
        assertTrue(first.notifications().findForRecipient("customer:customer").get(0).read());
        assertEquals(1, second.notifications().findForRecipient("customer:customer").size());
        assertFalse(second.notifications().findForRecipient("customer:customer").get(0).read());
        assertTrue(NotificationRepository.shared().findForRecipient("customer:customer").isEmpty());
    }

    @Test
    void testRepositoriesSharingOrderStorageAlsoShareTheInbox() {
        OrderRepository first = new OrderRepository();
        OrderRepository second = new OrderRepository();

        Order order = checkout(first, new RestaurantRepository(false));

        assertSame(first.notifications(), second.notifications());
        assertSame(order, second.findById(order.getOrderID()));
        List<Notification> messages = second.notifications().findForRecipient("customer:customer");
        assertEquals(1, messages.size());
        assertEquals(order.getOrderID(), messages.get(0).orderId());
    }
}
