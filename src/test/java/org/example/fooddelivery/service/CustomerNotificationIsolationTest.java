package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerNotificationIsolationTest {
    private static final Instant CREATED = Instant.parse("2026-11-01T08:00:00Z");
    private User customer;
    private RestaurantRepository restaurants;
    private OrderRepository orders;
    private CustomerServices services;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        OrderRepository.resetSharedStorage();
        customer = new User("InboxCustomer", "test-password", Role.Customer);
        restaurants = new RestaurantRepository(false);
        orders = isolatedOrders();
        services = service(orders);
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        OrderRepository.resetSharedStorage();
    }

    private OrderRepository isolatedOrders() {
        return new OrderRepository(false, new NotificationOutbox(
                Clock.fixed(CREATED, ZoneOffset.UTC), () -> false));
    }

    private CustomerServices service(OrderRepository repository) {
        return new CustomerServices(restaurants, repository, new UserRepository(false),
                new DriverRepository(false));
    }

    private ShoppingCart.Snapshot cart(String submission) {
        Restaurant restaurant = restaurants.findById(1);
        return new ShoppingCart.Snapshot(restaurant,
                List.of(new OrderItem(restaurant.getMenu().get(0), 2)), submission);
    }

    private Order checkout(CustomerServices target, User recipient, String submission) {
        return target.checkout(recipient, cart(submission), "Nablus");
    }

    private long unread(CustomerServices target, User recipient) {
        return target.notifications(recipient).stream().filter(n -> !n.read()).count();
    }

    @Test
    void testCheckoutDeliveryIsVisibleThroughInjectedServiceInbox() {
        Order saved = checkout(services, customer, "created");

        List<Notification> messages = services.notifications(customer);
        assertEquals(1, messages.size());
        Notification notification = messages.get(0);
        assertEquals(saved.getOrderID(), notification.orderId());
        assertEquals("customer:inboxcustomer", notification.recipient());
        assertEquals("customer:inboxcustomer/" + saved.getOrderID() + "/PENDING/none",
                notification.id());
        assertTrue(notification.message().contains("PENDING"));
        assertEquals(CREATED, notification.createdAt());
        assertFalse(notification.read());
        assertEquals(orders.notifications().findForRecipient("customer:inboxcustomer"), messages);
        assertTrue(NotificationRepository.shared().findForRecipient("customer:inboxcustomer").isEmpty());
    }

    @Test
    void testMarkReadUpdatesDeliveredRecordAndUnreadSnapshot() {
        checkout(services, customer, "read");
        Notification original = services.notifications(customer).get(0);
        assertEquals(1, unread(services, customer));

        services.markNotificationsRead(customer, List.of(original.id()));

        Notification read = services.notifications(customer).get(0);
        assertEquals(original.asRead(), read);
        assertEquals(0, unread(services, customer));
        assertTrue(orders.notifications().findForRecipient(original.recipient()).get(0).read());
    }

    @Test
    void testEqualEventIdsKeepIndependentServiceStorageAndReadState() {
        OrderRepository otherOrders = isolatedOrders();
        CustomerServices other = service(otherOrders);
        Order first = checkout(services, customer, "first");
        Order second = checkout(other, customer, "second");
        Notification original = services.notifications(customer).get(0);
        assertEquals(first.getOrderID(), second.getOrderID());
        assertEquals(original.id(), other.notifications(customer).get(0).id());

        services.markNotificationsRead(customer, List.of(original.id()));

        assertEquals(0, unread(services, customer));
        assertEquals(1, unread(other, customer));
        assertNotSame(orders.notifications(), otherOrders.notifications());
        assertFalse(other.notifications(customer).get(0).read());
        assertTrue(NotificationRepository.shared().findForRecipient(original.recipient()).isEmpty());
    }

    @Test
    void testSeparateServicesUsingSameRepositoryShareInboxAndReadState() {
        CustomerServices other = service(orders);
        checkout(services, customer, "same-storage");
        Notification original = services.notifications(customer).get(0);
        assertEquals(List.of(original), other.notifications(customer));

        other.markNotificationsRead(customer, List.of(original.id()));

        assertEquals(List.of(original.asRead()), services.notifications(customer));
        assertEquals(0, unread(services, customer));
        assertEquals(0, unread(other, customer));
    }

    @Test
    void testSharedRepositoriesRetainSharedInboxAcrossServices() {
        OrderRepository firstOrders = new OrderRepository();
        OrderRepository secondOrders = new OrderRepository();
        CustomerServices first = service(firstOrders);
        CustomerServices second = service(secondOrders);
        checkout(first, customer, "shared");
        Notification original = first.notifications(customer).get(0);
        assertSame(NotificationRepository.shared(), firstOrders.notifications());
        assertSame(firstOrders.notifications(), secondOrders.notifications());
        assertEquals(List.of(original), second.notifications(customer));

        second.markNotificationsRead(customer, List.of(original.id()));

        assertEquals(List.of(original.asRead()), first.notifications(customer));
        assertEquals(0, unread(second, customer));
        assertTrue(services.notifications(customer).isEmpty());
    }

    @Test
    void testReadAndUnreadCountsStayRestrictedToCustomerRecipient() {
        User other = new User("OtherCustomer", "test-password", Role.Customer);
        checkout(services, customer, "customer");
        checkout(services, other, "other");

        assertEquals(1, unread(services, customer));
        assertEquals(1, unread(services, other));
        assertTrue(services.notifications(customer).stream()
                .allMatch(n -> n.recipient().equals("customer:inboxcustomer")));
        assertTrue(services.notifications(other).stream()
                .allMatch(n -> n.recipient().equals("customer:othercustomer")));
    }

    @Test
    void testForeignRecipientIdsCannotBeMarkedRead() {
        User other = new User("OtherCustomer", "test-password", Role.Customer);
        checkout(services, customer, "customer");
        checkout(services, other, "other");
        Notification own = services.notifications(customer).get(0);
        Notification foreign = services.notifications(other).get(0);
        Notification restaurant = orders.notifications().findForRecipient("restaurant:1").get(0);
        orders.notifications().publish("driver:4", own.orderId(), "assignment", "Driver assigned.");
        String driverId = orders.notifications().findForRecipient("driver:4").get(0).id();

        services.markNotificationsRead(customer,
                List.of(own.id(), foreign.id(), restaurant.id(), driverId, "unknown"));

        assertEquals(0, unread(services, customer));
        assertEquals(1, unread(services, other));
        assertTrue(orders.notifications().findForRecipient("restaurant:1").stream()
                .noneMatch(Notification::read));
        assertFalse(orders.notifications().findForRecipient("driver:4").get(0).read());
    }

    @Test
    void testRecipientNormalizationMatchesDeliveredNotification() {
        checkout(services, customer, "normalized");
        User alias = new User(" INBOXCUSTOMER ", "test-password", Role.Customer);

        assertEquals(services.notifications(customer), services.notifications(alias));
        services.markNotificationsRead(alias, List.of(services.notifications(alias).get(0).id()));
        assertEquals(0, unread(services, customer));
    }

    @Test
    void testSubscriptionObservesCommittedInboxAndUnsubscribeStopsCallbacks() {
        Runnable listener = mock(Runnable.class);
        AtomicReference<List<Notification>> observed = new AtomicReference<>();
        doAnswer(call -> {
            observed.set(services.notifications(customer));
            return null;
        }).when(listener).run();
        Runnable unsubscribe = services.watchNotifications(customer, listener);
        Order saved;
        try {
            saved = checkout(services, customer, "subscription");
            verify(listener).run();
            assertEquals(services.notifications(customer), observed.get());
            assertEquals(saved.getOrderID(), observed.get().get(0).orderId());
        } finally {
            unsubscribe.run();
        }

        services.orders().updateOrderStatus(saved.getOrderID(), OrderStatus.CONFIRMED);

        verifyNoMoreInteractions(listener);
        assertEquals(2, unread(services, customer));
    }

    @Test
    void testMarkReadNotifiesAnotherServiceWithUpdatedUnreadSnapshot() {
        CustomerServices other = service(orders);
        Runnable listener = mock(Runnable.class);
        AtomicReference<List<Notification>> observed = new AtomicReference<>();
        doAnswer(call -> {
            observed.set(other.notifications(customer));
            return null;
        }).when(listener).run();
        checkout(services, customer, "read-subscription");
        String id = services.notifications(customer).get(0).id();
        Runnable unsubscribe = other.watchNotifications(customer, listener);
        try {
            services.markNotificationsRead(customer, List.of(id));

            verify(listener).run();
            assertEquals(other.notifications(customer), observed.get());
            assertTrue(observed.get().get(0).read());
            assertEquals(0, unread(other, customer));
        } finally {
            unsubscribe.run();
        }
    }

    @Test
    void testSubscriptionsIgnoreOtherStorageAndOtherCustomer() {
        Runnable listener = mock(Runnable.class);
        Runnable unsubscribe = services.watchNotifications(customer, listener);
        try {
            checkout(service(isolatedOrders()), customer, "other-storage");
            checkout(services, new User("OtherCustomer", "test-password", Role.Customer), "other-user");
            verifyNoInteractions(listener);

            checkout(services, customer, "own-storage");

            verify(listener).run();
            verifyNoMoreInteractions(listener);
        } finally {
            unsubscribe.run();
        }
    }

    @Test
    void testDuplicateDeliveryPreservesReadStateAndOriginalTimestamp() {
        Order saved = checkout(services, customer, "deduplication");
        services.markNotificationsRead(customer,
                List.of(services.notifications(customer).get(0).id()));
        Notification read = services.notifications(customer).get(0);

        new CustomerNotifier(orders.notifications()).update(saved);

        assertEquals(List.of(read), services.notifications(customer));
        assertEquals(CREATED, services.notifications(customer).get(0).createdAt());
        assertEquals(0, unread(services, customer));
    }

    @Test
    void testCheckoutRetryKeepsReadNotificationVisibleToAnotherService() {
        ShoppingCart.Snapshot request = cart("retry");
        Order saved = services.checkout(customer, request, "Nablus");
        services.markNotificationsRead(customer,
                List.of(services.notifications(customer).get(0).id()));
        Notification read = services.notifications(customer).get(0);
        CustomerServices other = service(orders);

        Order retried = services.checkout(customer, request, "Nablus");

        assertSame(saved, retried);
        assertEquals(List.of(read), other.notifications(customer));
        assertEquals(0, unread(other, customer));
    }

    @Test
    void testManagerCannotReadCustomerInbox() {
        checkout(services, customer, "authorization");
        User manager = new User(customer.getUsername(), "test-password", Role.Manger);

        assertThrows(SecurityException.class, () -> services.notifications(manager));
        assertEquals(1, unread(services, customer));
    }

    @Test
    void testManagerCannotMarkCustomerNotificationsRead() {
        checkout(services, customer, "authorization");
        String id = services.notifications(customer).get(0).id();
        User manager = new User(customer.getUsername(), "test-password", Role.Manger);

        assertThrows(SecurityException.class,
                () -> services.markNotificationsRead(manager, List.of(id)));
        assertEquals(1, unread(services, customer));
    }

    @Test
    void testManagerCannotSubscribeToCustomerInbox() {
        Runnable listener = mock(Runnable.class);
        User manager = new User(customer.getUsername(), "test-password", Role.Manger);

        assertThrows(SecurityException.class, () -> services.watchNotifications(manager, listener));
        checkout(services, customer, "authorization");
        verifyNoInteractions(listener);
    }
}
