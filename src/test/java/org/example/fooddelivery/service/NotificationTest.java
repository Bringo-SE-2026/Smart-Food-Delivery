package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationTest {
    private NotificationRepository inbox;
    private User customer;
    private Order order;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        NotificationRepository.resetSharedStorage();
        inbox = new NotificationRepository(true);
        customer = new User("Nana", "pass", Role.Customer);
        order = new Order(71, customer, new Restaurant(1, "Kitchen", true),
                List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 1)), 20, 3, "Nablus");
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        NotificationRepository.resetSharedStorage();
    }

    private List<Notification> messages() {
        return inbox.findForRecipient("customer:nana");
    }

    @Test
    void observerStoresImmutableCustomerMessageWithoutConsoleOutput() {
        PrintStream previous = System.out;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(output));
            new CustomerNotifier(inbox).update(order);
            new RestaurantNotifier(inbox).update(order);
            order.setDriver(new Driver(4, "Adam", 3, 5));
            new DriverNotifier(inbox).update(order);
        } finally {
            System.setOut(previous);
        }
        assertEquals("", output.toString());
        assertEquals(1, messages().size());
        assertFalse(messages().get(0).read());
        order.setOrderStatus(OrderStatus.CONFIRMED);
        assertTrue(messages().get(0).message().contains("PENDING"));
    }

    @Test
    void repeatedEventDoesNotDuplicateOrResetReadFlag() {
        CustomerNotifier notifier = new CustomerNotifier(inbox);
        notifier.update(order);
        inbox.markRead("customer:nana", List.of(messages().get(0).id()));
        notifier.update(order);
        assertEquals(1, messages().size());
        assertTrue(messages().get(0).read());
    }

    @Test
    void statusAndDriverAssignmentCreateSeparateNotifications() {
        CustomerNotifier notifier = new CustomerNotifier(inbox);
        notifier.update(order);
        order.setOrderStatus(OrderStatus.CONFIRMED);
        notifier.update(order);
        order.setDriver(new Driver(4, "Adam", 3, 5));
        notifier.update(order);
        List<Notification> events = messages();
        assertEquals(3, events.size());
        var byId = events.stream().collect(java.util.stream.Collectors.toMap(
                Notification::id, java.util.function.Function.identity()));
        String prefix = "customer:nana/71/";
        assertEquals(java.util.Set.of(prefix + "PENDING/none", prefix + "CONFIRMED/none",
                prefix + "CONFIRMED/4"), byId.keySet());
        for (Notification event : events) {
            assertEquals("customer:nana", event.recipient());
            assertEquals(71, event.orderId());
        }
        assertEquals("Order #71 is now PENDING.", byId.get(prefix + "PENDING/none").message());
        assertEquals("Order #71 is now CONFIRMED.", byId.get(prefix + "CONFIRMED/none").message());
        assertEquals("Order #71 is now CONFIRMED. Driver: Adam.",
                byId.get(prefix + "CONFIRMED/4").message());
    }

    @Test
    void testNotificationReadsAndReadUpdatesRemainRecipientIsolated() {
        new CustomerNotifier(inbox).update(order);
        new RestaurantNotifier(inbox).update(order);

        assertEquals(1, messages().size());
        assertTrue(inbox.findForRecipient("customer:other").isEmpty());
        assertEquals(1, inbox.findForRecipient("restaurant:1").size());
        inbox.markRead("customer:other", List.of(messages().get(0).id()));
        assertFalse(messages().get(0).read());
    }

    @Test
    void markVisibleReadDoesNotConsumeLaterMessages() {
        CustomerNotifier notifier = new CustomerNotifier(inbox);
        notifier.update(order);
        List<String> visible = messages().stream().map(Notification::id).toList();
        order.setOrderStatus(OrderStatus.CONFIRMED);
        notifier.update(order);
        inbox.markRead("customer:nana", visible);
        assertEquals(1, messages().stream().filter(n -> !n.read()).count());
    }

    @Test
    void listenersReceiveUpdatesAndCanUnsubscribe() {
        AtomicInteger updates = new AtomicInteger();
        Runnable stop = inbox.subscribe("customer:nana", updates::incrementAndGet);
        inbox.subscribe("customer:other", () -> fail("Wrong recipient"));
        CustomerNotifier notifier = new CustomerNotifier(inbox);
        notifier.update(order);
        assertEquals(1, updates.get());
        notifier.update(order);
        assertEquals(1, updates.get());
        stop.run();
        order.setOrderStatus(OrderStatus.CONFIRMED);
        notifier.update(order);
        assertEquals(1, updates.get());
    }

    @Test
    void brokenListenerDoesNotBlockOthers() {
        inbox.subscribe("customer:nana", () -> { throw new IllegalStateException("Closed view"); });
        AtomicInteger updates = new AtomicInteger();
        inbox.subscribe("customer:nana", updates::incrementAndGet);
        new CustomerNotifier(inbox).update(order);
        assertEquals(1, updates.get());
    }

    @Test
    void concurrentRetriesCreateOneNotification() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            CountDownLatch start = new CountDownLatch(1);
            var tasks = new java.util.ArrayList<Future<?>>();
            for (int i = 0; i < 6; i++) tasks.add(pool.submit(() -> {
                start.await();
                new CustomerNotifier(inbox).update(order);
                return null;
            }));
            start.countDown();
            for (Future<?> task : tasks) task.get(5, TimeUnit.SECONDS);
            assertEquals(1, messages().size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void emptyEventsDoNotPublish() {
        new CustomerNotifier(inbox).update(null);
        new RestaurantNotifier(inbox).update(null);
        new DriverNotifier(inbox).update(order);
        assertTrue(messages().isEmpty());
    }

    @Test
    void failedOrderSaveDoesNotPublishStatus() {
        OrderRepository orders = mock(OrderRepository.class);
        when(orders.findById(71)).thenReturn(order);
        doThrow(new IllegalStateException("Storage unavailable")).when(orders).saveOrder(any());
        OrderService service = new OrderService(orders);
        service.addObserver(new CustomerNotifier(inbox));
        assertThrows(IllegalStateException.class, () -> service.updateOrderStatus(71, OrderStatus.CONFIRMED));
        assertTrue(messages().isEmpty());
    }

    @Test
    void cancelledOrderProducesNotification() {
        OrderRepository orders = new OrderRepository(false);
        orders.saveOrder(order);
        OrderService service = new OrderService(orders);
        service.addObserver(new CustomerNotifier(inbox));
        service.cancelOrder(order.getOrderID());
        assertTrue(messages().get(0).message().contains("CANCELLED"));
    }

    @Test
    void missingUsernameDoesNotPublishAnUnaddressedMessage() {
        User anonymous = new User(null, "pass", Role.Customer);
        Order invalid = new Order(72, anonymous, order.getRestaurant(), List.of(), 20, 3, "Nablus");
        assertDoesNotThrow(() -> new CustomerNotifier(inbox).update(invalid));
        assertTrue(messages().isEmpty());
    }
    @Test
    void notificationServiceRequiresCustomerRole() {
        CustomerServices service = new CustomerServices(new RestaurantRepository(false),
                new OrderRepository(false), new UserRepository(false), new DriverRepository(false));
        User manager = new User("manager", "pass", Role.Manger);
        assertThrows(SecurityException.class, () -> service.notifications(manager));
        assertThrows(SecurityException.class, () -> service.markNotificationsRead(manager, List.of("id")));
        assertThrows(SecurityException.class, () -> service.watchNotifications(null, () -> {}));
    }
    @Test
    void newestFirstOrderingUsesDescendingIdForEqualTimestamps() {
        Instant older = Instant.parse("2026-10-30T00:00:00Z");
        Instant newer = Instant.parse("2026-10-31T00:00:00Z");
        try (var clock = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            clock.when(Instant::now).thenReturn(newer, older, newer);
            inbox.publish("customer:nana", 71, "CONFIRMED/4", "Driver assigned");
            inbox.publish("customer:nana", 71, "PENDING/none", "Pending");
            inbox.publish("customer:nana", 71, "CONFIRMED/none", "Confirmed");
        }
        List<Notification> events = messages();
        assertEquals(List.of("customer:nana/71/CONFIRMED/none", "customer:nana/71/CONFIRMED/4",
                "customer:nana/71/PENDING/none"), events.stream().map(Notification::id).toList());
        assertEquals(List.of(newer, newer, older), events.stream().map(Notification::createdAt).toList());
    }

    @Test
    void testCustomerRecipientNormalizesUsernameCaseAndWhitespace() {
        assertEquals("customer:nana", NotificationRepository.customerRecipient(" NANA "));
    }

    @Test
    void checkoutAndManagerLifecyclePublishToSameInbox() {
        RestaurantRepository restaurants = new RestaurantRepository(false);
        OrderRepository orders = new OrderRepository(false);
        UserRepository users = new UserRepository(false);
        DriverRepository drivers = new DriverRepository(false);
        CustomerServices customers = new CustomerServices(restaurants, orders, users, drivers);
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, users);
        User manager = new User("manager", "pass", Role.Manger);
        customer.setAddress("Nablus");
        Restaurant restaurant = restaurants.findById(1);
        ShoppingCart.Snapshot cart = new ShoppingCart.Snapshot(restaurant,
                List.of(new OrderItem(restaurant.getMenu().get(0), 1)), "notification-checkout");
        Order saved = customers.checkout(customer, cart, "Nablus");
        customers.checkout(customer, cart, "Nablus");
        assertEquals(1, customers.notifications(customer).size());
        managers.advanceOrderStatus(manager, saved.getOrderID(), OrderStatus.CONFIRMED);
        managers.advanceOrderStatus(manager, saved.getOrderID(), OrderStatus.PREPARING);
        managers.advanceOrderStatus(manager, saved.getOrderID(), OrderStatus.READY);
        managers.assignDriver(manager, saved.getOrderID(), new NearestDriverStrategy());
        managers.advanceOrderStatus(manager, saved.getOrderID(), OrderStatus.OUT_FOR_DELIVERY);
        managers.recordCashPayment(manager, saved.getOrderID(), saved.getFinalPrice());
        managers.advanceOrderStatus(manager, saved.getOrderID(), OrderStatus.DELIVERED);
        assertEquals(7, customers.notifications(customer).size());
        String deliveredId = "customer:nana/" + saved.getOrderID() + "/DELIVERED/"
                + saved.getDriver().getDriverID();
        Notification delivered = customers.notifications(customer).stream()
                .filter(event -> event.id().equals(deliveredId)).findFirst().orElseThrow();
        assertEquals("Order #" + saved.getOrderID() + " is now DELIVERED. Driver: "
                + saved.getDriver().getDriverName() + ".", delivered.message());
    }

    @Test
    void jdbcWritesDeduplicateAndScopeReadUpdatesToRecipient() throws Exception {
        Connection connection = mock(Connection.class);
        Statement ddl = mock(Statement.class);
        PreparedStatement statement = mock(PreparedStatement.class);

        when(connection.createStatement()).thenReturn(ddl);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeUpdate()).thenReturn(1, 0);

        DatabaseConnection.setConnectionSupplier(() -> connection);
        NotificationRepository repository = new NotificationRepository(false);
        AtomicInteger changed = new AtomicInteger();

        repository.subscribe("customer:nana", changed::incrementAndGet);
        repository.publish("customer:nana", 71, "PENDING", "Placed");
        repository.publish("customer:nana", 71, "PENDING", "Placed");

        assertEquals(1, changed.get());
        verify(connection, times(2)).prepareStatement(
                contains("ON CONFLICT (notification_id) DO NOTHING"));

        repository.markRead("customer:nana", List.of("id"));

        verify(connection).prepareStatement(
                contains("WHERE recipient = ? AND notification_id = ?"));
        verify(statement).setString(1, "customer:nana");
        verify(statement).setString(2, "id");
        verify(statement).executeBatch();
    }

    @Test
    void jdbcLoadsExistingInboxWithReadState() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.createStatement()).thenReturn(mock(Statement.class));

        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);

        ResultSet rows = mock(ResultSet.class);
        when(statement.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, false);
        when(rows.getString(1)).thenReturn("id");
        when(rows.getString(2)).thenReturn("customer:nana");
        when(rows.getInt(3)).thenReturn(71);
        when(rows.getString(4)).thenReturn("Delivered");
        when(rows.getTimestamp(5)).thenReturn(
                Timestamp.from(Instant.parse("2026-10-31T08:00:00Z")));
        when(rows.getBoolean(6)).thenReturn(true);

        DatabaseConnection.setConnectionSupplier(() -> connection);

        List<Notification> messages = new NotificationRepository(false)
                .findForRecipient("customer:nana");

        assertEquals(1, messages.size());
        assertTrue(messages.get(0).read());
        verify(statement).setString(1, "customer:nana");
    }

    @Test
    void storageFailureIsReportedAndDoesNotSignalDelivery() throws Exception {
        DatabaseConnection.setConnectionSupplier(() -> {
            throw new SQLException("Offline");
        });

        NotificationRepository repository = new NotificationRepository(false);
        AtomicInteger events = new AtomicInteger();
        repository.subscribe("customer:nana", events::incrementAndGet);

        assertThrows(IllegalStateException.class,
                () -> repository.publish(
                        "customer:nana", 71, "PENDING", "Placed"));

        assertThrows(IllegalStateException.class,
                () -> repository.findForRecipient("customer:nana"));

        assertThrows(IllegalStateException.class,
                () -> repository.markRead("customer:nana", List.of("id")));

        assertEquals(0, events.get());
    }

}
