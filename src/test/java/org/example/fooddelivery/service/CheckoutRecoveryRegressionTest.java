package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CheckoutRecoveryRegressionTest {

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
    void testRestaurantCoordinateWriteFailureDoesNotRetryWithoutCoordinates() throws Exception {
        DatabaseConnection.setDatabaseUrlForTesting("jdbc:postgresql://127.0.0.1:1/unreachable_db");
        RestaurantRepository isolatedRest = RestaurantRepository.createIsolated();
        DriverRepository isolatedDrivers = DriverRepository.createIsolated();
        OrderRepository isolatedOrders = OrderRepository.createIsolated();
        UserRepository isolatedUsers = UserRepository.createIsolated();
        Connection conn = mock(Connection.class);
        PreparedStatement stmt = mock(PreparedStatement.class);
        ResultSet emptyRs = mock(ResultSet.class);
        when(conn.prepareStatement(anyString())).thenReturn(stmt);
        when(stmt.executeQuery()).thenReturn(emptyRs);
        when(emptyRs.next()).thenReturn(false);

        DatabaseConnection.setConnectionSupplier(() -> conn);
        when(stmt.executeUpdate()).thenThrow(new SQLException("column latitude does not exist"));
        Restaurant restWithCoords = new Restaurant(77, "Coord Rest", true, "Fast Food", 32.2211, 35.2544);

        assertThrows(IllegalStateException.class, () -> isolatedRest.saveRestaurant(restWithCoords));
        verify(conn, never()).prepareStatement(
                "INSERT INTO restaurants (restaurant_id, name, is_open, category) VALUES (?, ?, ?, ?) "
                        + "ON CONFLICT (restaurant_id) DO UPDATE SET name = EXCLUDED.name, is_open = EXCLUDED.is_open, category = EXCLUDED.category");
        DatabaseConnection.resetConnectionState();
    }

    @Test
    void checkoutSucceedsWhenProfileUpdateFailsAndRetryDoesNotCreateDuplicateOrderOrNotification() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();

        java.util.concurrent.atomic.AtomicBoolean failProfileUpdate = new java.util.concurrent.atomic.AtomicBoolean(true);
        UserRepository flakyUserRepo = new UserRepository(false) {
            @Override
            public void updateUser(User user) {
                if (failProfileUpdate.get()) {
                    throw new IllegalStateException("Simulated profile DB write failure");
                }
                super.updateUser(user);
            }
        };

        CustomerServices services = new CustomerServices(restRepo, orderRepo, flakyUserRepo, driverRepo);
        java.util.concurrent.atomic.AtomicInteger orderNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        services.orders().addObserver(o -> orderNotifications.incrementAndGet());

        User customer = flakyUserRepo.findByUsername("Nbogh");
        assertEquals("Nablus", customer.getAddress());
        Restaurant r1 = restRepo.findById(1);
        MenuItem burger = r1.getMenu().get(0);
        ShoppingCart.Snapshot snapshot = new ShoppingCart.Snapshot(r1, List.of(new OrderItem(burger, 1)));

        int initialOrderCount = orderRepo.getAllOrders().size();

        Order firstAttempt = assertDoesNotThrow(
                () -> services.checkout(customer, snapshot, "Rafidia, Nablus"));
        assertNotNull(firstAttempt);
        assertEquals(initialOrderCount + 1, orderRepo.getAllOrders().size());
        assertEquals(1, orderNotifications.get());
        assertNotNull(services.getLastCheckoutWarning());
        assertEquals("Nablus", customer.getAddress());

        Order secondAttempt = assertDoesNotThrow(
                () -> services.checkout(customer, snapshot, "Rafidia, Nablus"));
        assertEquals(firstAttempt.getOrderID(), secondAttempt.getOrderID());
        assertEquals(initialOrderCount + 1, orderRepo.getAllOrders().size(), "Retry must not create a duplicate order");
        assertEquals(1, orderNotifications.get(), "Retry must not send duplicate observer notifications");

        failProfileUpdate.set(false);
        Order thirdAttempt = assertDoesNotThrow(
                () -> services.checkout(customer, snapshot, "Rafidia, Nablus"));
        assertEquals(firstAttempt.getOrderID(), thirdAttempt.getOrderID());
        assertEquals(initialOrderCount + 1, orderRepo.getAllOrders().size());
        assertEquals(1, orderNotifications.get());
        assertEquals("Rafidia, Nablus", customer.getAddress());

        Order fourthAttemptAfterRecovery = assertDoesNotThrow(
                () -> services.checkout(customer, snapshot, "Rafidia, Nablus"));
        assertEquals(firstAttempt.getOrderID(), fourthAttemptAfterRecovery.getOrderID());
        assertEquals(initialOrderCount + 1, orderRepo.getAllOrders().size());
        assertEquals(1, orderNotifications.get());

        failProfileUpdate.set(true);
        ShoppingCart cart = new ShoppingCart();
        cart.add(r1, burger, 1);
        ShoppingCart.Snapshot firstOrderSnapshot = cart.snapshot();
        Order orderBeforeCancel = services.checkout(customer, firstOrderSnapshot, "Beit Wazan, Nablus");
        assertNotNull(services.getLastCheckoutWarning());
        assertEquals(OrderStatus.PENDING, orderBeforeCancel.getOrderStatus());

        Order cancelledOrder = services.cancel(customer, orderBeforeCancel.getOrderID());
        assertEquals(OrderStatus.CANCELLED, cancelledOrder.getOrderStatus());

        int countAfterCancel = orderRepo.getAllOrders().size();
        int notificationsAfterCancel = orderNotifications.get();
        Order replayedCancelled = services.checkout(customer, firstOrderSnapshot, "Beit Wazan, Nablus");
        assertEquals(orderBeforeCancel.getOrderID(), replayedCancelled.getOrderID());
        assertEquals(OrderStatus.CANCELLED, replayedCancelled.getOrderStatus());
        assertEquals(countAfterCancel, orderRepo.getAllOrders().size(),
                "Replaying a cancelled order's submissionId must not create a new PENDING order");
        assertEquals(notificationsAfterCancel, orderNotifications.get());

        ShoppingCart.Snapshot reorderSnapshot = cart.snapshot();
        assertNotEquals(firstOrderSnapshot.submissionId(), reorderSnapshot.submissionId());
        Order newOrderAfterCancel = services.checkout(customer, reorderSnapshot, "Beit Wazan, Nablus");
        assertNotEquals(orderBeforeCancel.getOrderID(), newOrderAfterCancel.getOrderID(),
                "Re-ordering the same meal and address must create a new order, not return the old cancelled order");
        assertEquals(OrderStatus.PENDING, newOrderAfterCancel.getOrderStatus());

        ShoppingCart.Snapshot anotherNewOrderSnapshot = cart.snapshot();
        Order secondActiveOrder = services.checkout(customer, anotherNewOrderSnapshot, "Beit Wazan, Nablus");
        assertNotEquals(newOrderAfterCancel.getOrderID(), secondActiveOrder.getOrderID(),
                "A distinct checkout submission with identical items and address must create a new order");
    }

    @Test
    void testCompletedCheckoutRetryDoesNotCreateOrNotifyTwice() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();

        AtomicBoolean failProfile = new AtomicBoolean(false);
        UserRepository controllableUserRepo = new UserRepository(false) {
            @Override
            public void updateUser(User user) {
                if (failProfile.get()) {
                    throw new IllegalStateException("Simulated profile persistence failure");
                }
                super.updateUser(user);
            }
        };

        CustomerServices services = new CustomerServices(restRepo, orderRepo, controllableUserRepo, driverRepo);
        java.util.concurrent.atomic.AtomicInteger creationNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        services.orders().addObserver(o -> {
            if (o.getOrderStatus() == OrderStatus.PENDING) {
                creationNotifications.incrementAndGet();
            }
        });

        User customer = controllableUserRepo.findByUsername("Nbogh");
        User otherCustomer = controllableUserRepo.findByUsername("Ahmad");
        Restaurant r1 = restRepo.findById(1);
        MenuItem burger = r1.getMenu().get(0);
        MenuItem fries = r1.getMenu().size() > 1 ? r1.getMenu().get(1) : new MenuItem(2, "Fries", 10.0, true);
        if (r1.getMenu().size() <= 1) {
            r1.addMenuItem(fries);
            restRepo.saveMenuItem(r1.getId(), fries);
        }

        ShoppingCart.Snapshot snapSuccess = new ShoppingCart.Snapshot(
                r1, List.of(new OrderItem(burger, 1)), "sub-success-1");
        int baseCount = orderRepo.getAllOrders().size();
        Order firstSuccess = services.checkout(customer, snapSuccess, "Rafidia, Nablus", "Standard", null, "sub-success-1");
        assertEquals(baseCount + 1, orderRepo.getAllOrders().size());
        assertEquals(1, creationNotifications.get());

        Order duplicateSuccess = services.checkout(customer, snapSuccess, "Rafidia, Nablus", "Standard", null, "sub-success-1");
        assertEquals(firstSuccess.getOrderID(), duplicateSuccess.getOrderID());
        assertEquals(baseCount + 1, orderRepo.getAllOrders().size(),
                "Repeating an already succeeded submissionId must not create a second order");
        assertEquals(1, creationNotifications.get(),
                "Repeating an already succeeded submissionId must not fire a second creation notification");
    }

    @Test
    void testInterleavedCheckoutRecoveryAndCancelledReplayRetainSubmissionIdentity() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();

        AtomicBoolean failProfile = new AtomicBoolean(false);
        UserRepository controllableUserRepo = new UserRepository(false) {
            @Override
            public void updateUser(User user) {
                if (failProfile.get()) {
                    throw new IllegalStateException("Simulated profile persistence failure");
                }
                super.updateUser(user);
            }
        };

        CustomerServices services = new CustomerServices(restRepo, orderRepo, controllableUserRepo, driverRepo);
        java.util.concurrent.atomic.AtomicInteger creationNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        services.orders().addObserver(o -> {
            if (o.getOrderStatus() == OrderStatus.PENDING) {
                creationNotifications.incrementAndGet();
            }
        });

        User customer = controllableUserRepo.findByUsername("Nbogh");
        User otherCustomer = controllableUserRepo.findByUsername("Ahmad");
        Restaurant r1 = restRepo.findById(1);
        MenuItem burger = r1.getMenu().get(0);
        MenuItem fries = r1.getMenu().size() > 1 ? r1.getMenu().get(1) : new MenuItem(2, "Fries", 10.0, true);
        if (r1.getMenu().size() <= 1) {
            r1.addMenuItem(fries);
            restRepo.saveMenuItem(r1.getId(), fries);
        }
        customer.setAddress("Rafidia, Nablus");

        failProfile.set(true);
        ShoppingCart.Snapshot snapA = new ShoppingCart.Snapshot(
                r1, List.of(new OrderItem(burger, 1)), "sub-multi-A");
        ShoppingCart.Snapshot snapB = new ShoppingCart.Snapshot(
                r1, List.of(new OrderItem(burger, 2)), "sub-multi-B");

        Order orderA = services.checkout(customer, snapA, "Beit Wazan, Nablus", "Standard", null, "sub-multi-A");
        assertNotNull(services.consumeLastCheckoutWarning());
        assertEquals("Rafidia, Nablus", customer.getAddress(), "Unsaved profile change must not mutate active customer");

        Order orderB = services.checkout(customer, snapB, "Old City, Nablus", "Standard", null, "sub-multi-B");
        assertNotEquals(orderA.getOrderID(), orderB.getOrderID());
        int countAfterAB = orderRepo.getAllOrders().size();
        int notifAfterAB = creationNotifications.get();

        failProfile.set(false);
        Order retryA1 = services.checkout(customer, snapA, "Beit Wazan, Nablus", "Standard", null, "sub-multi-A");
        assertEquals(orderA.getOrderID(), retryA1.getOrderID());
        assertEquals(countAfterAB, orderRepo.getAllOrders().size(),
                "Submission B must not overwrite Submission A's deduplication record");
        assertEquals(notifAfterAB, creationNotifications.get());
        assertEquals("Beit Wazan, Nablus", customer.getAddress());

        Order retryA2 = services.checkout(customer, snapA, "Beit Wazan, Nablus", "Standard", null, "sub-multi-A");
        assertEquals(orderA.getOrderID(), retryA2.getOrderID());
        assertEquals(countAfterAB, orderRepo.getAllOrders().size(),
                "Profile recovery must not erase the completed submission record");
        assertEquals(notifAfterAB, creationNotifications.get());

        services.cancel(customer, orderB.getOrderID());
        assertEquals(OrderStatus.CANCELLED, orderRepo.findById(orderB.getOrderID()).getOrderStatus());
        Order replayCancelledB = services.checkout(customer, snapB, "Old City, Nablus", "Standard", null, "sub-multi-B");
        assertEquals(orderB.getOrderID(), replayCancelledB.getOrderID());
        assertEquals(OrderStatus.CANCELLED, replayCancelledB.getOrderStatus());
        assertEquals(countAfterAB, orderRepo.getAllOrders().size());
    }

    @Test
    void testConflictingCheckoutRetriesPreserveProfileUntilMatchingRetry() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();

        AtomicBoolean failProfile = new AtomicBoolean(false);
        UserRepository controllableUserRepo = new UserRepository(false) {
            @Override
            public void updateUser(User user) {
                if (failProfile.get()) {
                    throw new IllegalStateException("Simulated profile persistence failure");
                }
                super.updateUser(user);
            }
        };

        CustomerServices services = new CustomerServices(restRepo, orderRepo, controllableUserRepo, driverRepo);
        java.util.concurrent.atomic.AtomicInteger creationNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        services.orders().addObserver(o -> {
            if (o.getOrderStatus() == OrderStatus.PENDING) {
                creationNotifications.incrementAndGet();
            }
        });

        User customer = controllableUserRepo.findByUsername("Nbogh");
        User otherCustomer = controllableUserRepo.findByUsername("Ahmad");
        Restaurant r1 = restRepo.findById(1);
        MenuItem burger = r1.getMenu().get(0);
        MenuItem fries = r1.getMenu().size() > 1 ? r1.getMenu().get(1) : new MenuItem(2, "Fries", 10.0, true);
        if (r1.getMenu().size() <= 1) {
            r1.addMenuItem(fries);
            restRepo.saveMenuItem(r1.getId(), fries);
        }

        failProfile.set(true);
        customer.setAddress("Nablus");
        ShoppingCart.Snapshot snapConflictOrig = new ShoppingCart.Snapshot(
                r1, List.of(new OrderItem(burger, 1)), "sub-conflict-1");
        Order origStdOrder = services.checkout(
                customer, snapConflictOrig, "Rafidia, Nablus", "Standard", null, "sub-conflict-1");
        assertNotNull(origStdOrder);
        assertEquals("Nablus", customer.getAddress());

        failProfile.set(false);
        ShoppingCart.Snapshot snapConflictTwoItems = new ShoppingCart.Snapshot(
                r1, List.of(new OrderItem(burger, 2)), "sub-conflict-1");
        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, snapConflictTwoItems, "Beit Wazan, Nablus", "Express", null, "sub-conflict-1"));
        assertEquals("Nablus", customer.getAddress(),
                "Conflicting retry must not update the customer's profile");

        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, snapConflictOrig, "Beit Wazan, Nablus", "Standard", null, "sub-conflict-1"));
        assertEquals("Nablus", customer.getAddress());

        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, snapConflictOrig, "Rafidia, Nablus", "Express", null, "sub-conflict-1"));

        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(
                        customer, snapConflictOrig, "Rafidia, Nablus", "Scheduled",
                        LocalDateTime.now().plusHours(2), "sub-conflict-1"));

        assertThrows(SecurityException.class,
                () -> services.checkout(otherCustomer, snapConflictOrig, "Rafidia, Nablus", "Standard", null, "sub-conflict-1"));

        Order validRetry = services.checkout(
                customer, snapConflictOrig, "Rafidia, Nablus", "Standard", null, "sub-conflict-1");
        assertEquals(origStdOrder.getOrderID(), validRetry.getOrderID());
        assertEquals("Rafidia, Nablus", customer.getAddress());
    }

    @Test
    void testConcurrentCheckoutRetriesCreateAndNotifyOnce() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();

        AtomicBoolean failProfile = new AtomicBoolean(false);
        UserRepository controllableUserRepo = new UserRepository(false) {
            @Override
            public void updateUser(User user) {
                if (failProfile.get()) {
                    throw new IllegalStateException("Simulated profile persistence failure");
                }
                super.updateUser(user);
            }
        };

        CustomerServices services = new CustomerServices(restRepo, orderRepo, controllableUserRepo, driverRepo);
        java.util.concurrent.atomic.AtomicInteger creationNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        services.orders().addObserver(o -> {
            if (o.getOrderStatus() == OrderStatus.PENDING) {
                creationNotifications.incrementAndGet();
            }
        });

        User customer = controllableUserRepo.findByUsername("Nbogh");
        User otherCustomer = controllableUserRepo.findByUsername("Ahmad");
        Restaurant r1 = restRepo.findById(1);
        MenuItem burger = r1.getMenu().get(0);
        MenuItem fries = r1.getMenu().size() > 1 ? r1.getMenu().get(1) : new MenuItem(2, "Fries", 10.0, true);
        if (r1.getMenu().size() <= 1) {
            r1.addMenuItem(fries);
            restRepo.saveMenuItem(r1.getId(), fries);
        }

        ShoppingCart.Snapshot concurrentSnap = new ShoppingCart.Snapshot(
                r1, List.of(new OrderItem(burger, 1)), "sub-concurrent-1");
        int ordersBeforeConcurrent = orderRepo.getAllOrders().size();
        int notifsBeforeConcurrent = creationNotifications.get();
        java.util.concurrent.CountDownLatch startLatch = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        java.util.List<java.util.concurrent.Future<Order>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            futures.add(pool.submit(() -> {
                startLatch.await();
                return services.checkout(customer, concurrentSnap, "Rafidia, Nablus", "Standard", null, "sub-concurrent-1");
            }));
        }
        startLatch.countDown();
        int expectedConcurrentOrderId = futures.get(0).get().getOrderID();
        for (java.util.concurrent.Future<Order> f : futures) {
            assertEquals(expectedConcurrentOrderId, f.get().getOrderID());
        }
        pool.shutdownNow();
        assertEquals(ordersBeforeConcurrent + 1, orderRepo.getAllOrders().size(),
                "Concurrent calls with the same submissionId must create only one order");
        assertEquals(notifsBeforeConcurrent + 1, creationNotifications.get(),
                "Concurrent calls with the same submissionId must send only one creation notification");
    }

    @Test
    void testCartSubmissionIdentityTracksRetryAndEditableContext() throws Exception {
        Restaurant r1 = RestaurantRepository.createIsolated().findById(1);
        MenuItem burger = r1.getMenu().get(0);

        ShoppingCart coordinatedCart = new ShoppingCart();
        coordinatedCart.add(r1, burger, 1);
        ShoppingCart.Snapshot attempt1 = coordinatedCart.checkoutSnapshot("Rafidia, Nablus", "Standard", null);
        ShoppingCart.Snapshot attempt1Retry = coordinatedCart.checkoutSnapshot("Rafidia, Nablus", "Standard", null);
        assertEquals(attempt1.submissionId(), attempt1Retry.submissionId(),
                "Retrying the same checkout attempt without changes must retain the same submissionId");

        ShoppingCart.Snapshot addressChanged = coordinatedCart.checkoutSnapshot("Beit Wazan, Nablus", "Standard", null);
        assertNotEquals(attempt1.submissionId(), addressChanged.submissionId(),
                "Changing delivery address must generate a new submissionId");

        ShoppingCart.Snapshot typeChanged = coordinatedCart.checkoutSnapshot("Beit Wazan, Nablus", "Express", null);
        assertNotEquals(addressChanged.submissionId(), typeChanged.submissionId(),
                "Changing order type must generate a new submissionId");

        LocalDateTime sched1 = LocalDateTime.now().plusHours(2);
        LocalDateTime sched2 = LocalDateTime.now().plusHours(3);
        ShoppingCart.Snapshot schedSnap1 = coordinatedCart.checkoutSnapshot("Beit Wazan, Nablus", "Scheduled", sched1);
        ShoppingCart.Snapshot schedSnap1Retry = coordinatedCart.checkoutSnapshot("Beit Wazan, Nablus", "Scheduled", sched1);
        assertEquals(schedSnap1.submissionId(), schedSnap1Retry.submissionId());
        ShoppingCart.Snapshot schedSnap2 = coordinatedCart.checkoutSnapshot("Beit Wazan, Nablus", "Scheduled", sched2);
        assertNotEquals(schedSnap1.submissionId(), schedSnap2.submissionId(),
                "Changing scheduled time must generate a new submissionId");

        coordinatedCart.setQuantity(burger.getId(), 2);
        ShoppingCart.Snapshot qtyChanged = coordinatedCart.checkoutSnapshot("Beit Wazan, Nablus", "Scheduled", sched2);
        assertNotEquals(schedSnap2.submissionId(), qtyChanged.submissionId(),
                "Changing cart quantity must generate a new submissionId");

        coordinatedCart.clear();
        coordinatedCart.add(r1, burger, 2);
        ShoppingCart.Snapshot freshCheckoutSameItems = coordinatedCart.checkoutSnapshot("Beit Wazan, Nablus", "Scheduled", sched2);
        assertNotEquals(qtyChanged.submissionId(), freshCheckoutSameItems.submissionId(),
                "A genuinely new checkout after clearing the cart must generate a new submissionId even with identical items");
    }

    private Object submissionRecord(double[] coords, boolean pending)
            throws ReflectiveOperationException {
        var lookup = java.lang.invoke.MethodHandles.lookup();
        var recordType = lookup.findClass(CustomerServices.class.getName() + "$SubmissionRecord");
        var requestType = lookup.findClass(CustomerServices.class.getName() + "$RequestFingerprint");
        var constructor = recordType.getDeclaredConstructor(
                String.class, String.class, requestType, Order.class, double[].class, boolean.class);
        constructor.setAccessible(true);
        return constructor.newInstance("submission-1", "customer", null, null, coords, pending);
    }

    @Test
    void submissionRecordsWithEqualCoordinatesHaveEqualHashCodes()
            throws ReflectiveOperationException {
        var first = submissionRecord(new double[]{32.22, 35.25}, false);
        var second = submissionRecord(new double[]{32.22, 35.25}, false);

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertTrue(first.toString().contains("destCoords=[32.22, 35.25]"));
    }

    @Test
    void submissionRecordsDifferWhenCoordinatesOrPendingStatusChange()
            throws ReflectiveOperationException {
        var original = submissionRecord(new double[]{32.22, 35.25}, false);
        var differentLongitude = submissionRecord(new double[]{32.22, 35.26}, false);
        var differentStatus = submissionRecord(new double[]{32.22, 35.25}, true);

        assertNotEquals(original, differentLongitude);
        assertNotEquals(original, differentStatus);
    }
    @Test
    void submissionRecordEqualsItself() throws ReflectiveOperationException {
        var record = submissionRecord(new double[]{32.22, 35.25}, false);

        assertTrue(record.equals(record));
    }

    @Test
    void submissionRecordRejectsOtherTypes() throws ReflectiveOperationException {
        var record = submissionRecord(new double[]{32.22, 35.25}, false);

        assertFalse(record.equals(new Object()));
    }
}