package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.*;
import org.example.fooddelivery.service.observer.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationOutboxTest {
    private static final Instant START = Instant.parse("2026-11-01T08:00:00Z");
    private final User customer = new User("OutboxCustomer", "pass", Role.Customer);
    private final User manager = new User("manager", "pass", Role.Manger);
    private MutableClock clock;
    private NotificationOutbox outbox;
    private NotificationRepository inbox;
    private OrderRepository orders;
    private DriverRepository drivers;
    private RestaurantRepository restaurants;
    private OrderService service;

    private static class MutableClock extends Clock {
        private volatile Instant now = START;
        void advance(long seconds) { now = now.plusSeconds(seconds); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        DatabaseConnection.clearTemporaryStorage();
        clock = new MutableClock();
        outbox = new NotificationOutbox(clock, () -> false);
        inbox = spy(new NotificationRepository(true));
        orders = spy(new OrderRepository(false, outbox));
        drivers = spy(new DriverRepository(false));
        doNothing().when(orders).syncFromDatabase();
        doNothing().when(drivers).syncFromDatabase();
        restaurants = new RestaurantRepository(false);
        service = new OrderService(orders, drivers);
        service.addObserver(new CustomerNotifier(inbox));
        customer.setAddress("Nablus");
    }

    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    private Order create(int kind) {
        Restaurant r = restaurants.findById(1);
        List<OrderItem> items = List.of(new OrderItem(r.getMenu().get(0), 2));
        return switch (kind) {
            case 0 -> service.createOrder(customer, r, items, 3, "Nablus");
            case 1 -> service.createExpressOrder(customer, r, items, 3, "Nablus");
            default -> service.createScheduledOrder(customer, r, items, 3, "Nablus", LocalDateTime.now().plusDays(1));
        };
    }

    private List<Notification> messages() {
        return inbox.findForRecipient("customer:outboxcustomer");
    }

    @Test void allCreationTypesCaptureBuiltInEventsAndOtherObserversRunOnlyOnceAfterSave() {
        service.addObserver(new RestaurantNotifier(inbox));
        service.addObserver(new DriverNotifier(inbox));
        AtomicInteger arbitrary = new AtomicInteger();
        service.addObserver(order -> { throw new IllegalStateException("Unrelated observer failed"); });
        service.addObserver(order -> {
            assertSame(order, orders.findById(order.getOrderID()));
            arbitrary.incrementAndGet();
        });
        assertInstanceOf(StandardOrder.class, create(0));
        assertInstanceOf(ExpressOrder.class, create(1));
        assertInstanceOf(ScheduledOrder.class, create(2));
        assertEquals(3, arbitrary.get());
        assertEquals(3, messages().size());
        assertEquals(3, inbox.findForRecipient("restaurant:1").size());
        assertEquals(0, outbox.pendingMemoryCount());
        assertEquals(0, outbox.dispatchBatch(32));
        assertEquals(3, arbitrary.get());
    }

    @Test void failedDispatchKeepsImmutableOriginalMessageTimestampAndRecipientUntilRecovery() {
        doThrow(new IllegalStateException("Inbox temporarily offline")).when(inbox).deliverInMemory(any());
        AtomicInteger arbitrary = new AtomicInteger();
        service.addObserver(o -> arbitrary.incrementAndGet());
        Order order = create(0);
        assertSame(order, orders.findById(order.getOrderID()));
        assertEquals(1, outbox.pendingMemoryCount());
        assertTrue(messages().isEmpty());
        order.setOrderStatus(OrderStatus.CONFIRMED);
        order.setDriver(new Driver(30, "Later driver", 0, 0));
        assertEquals(0, outbox.dispatchBatch(32));
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(1);
        assertEquals(1, outbox.dispatchBatch(32));
        Notification delivered = messages().get(0);
        assertEquals("customer:outboxcustomer/" + order.getOrderID() + "/PENDING/none", delivered.id());
        assertEquals("customer:outboxcustomer", delivered.recipient());
        assertEquals(order.getOrderID(), delivered.orderId());
        assertEquals("Order #" + order.getOrderID() + " is now PENDING.", delivered.message());
        assertEquals(START, delivered.createdAt());
        assertEquals(1, arbitrary.get(), "Dispatch must not replay arbitrary observers");
    }

    @Test void failedOrderInsertionQueuesNothingAndCannotBeDispatched() {
        Order existing = create(0);
        int initial = messages().size();
        Order duplicate = new StandardOrder(existing.getOrderID(), customer, restaurants.findById(1), List.of(), 99, 3, "Nablus");
        assertThrows(IllegalStateException.class, () -> orders.insertOrder(duplicate));
        assertSame(existing, orders.findById(existing.getOrderID()));
        assertEquals(initial, messages().size());
        assertEquals(0, outbox.pendingMemoryCount());
        assertEquals(0, outbox.dispatchBatch(32));
    }

    @Test void insertionBeforeAcknowledgementFailureAndRepeatedDispatchPreserveReadStateAndTimestamp() {
        AtomicBoolean crash = new AtomicBoolean(true);
        doAnswer(inv -> {
            inv.callRealMethod();
            if (crash.getAndSet(false)) {
                Notification n = inv.getArgument(0);
                inbox.markRead(n.recipient(), List.of(n.id()));
                throw new IllegalStateException("Crash after inbox insert, before acknowledgement");
            }
            return null;
        }).when(inbox).deliverInMemory(any());
        Order order = create(0);
        assertEquals(1, messages().size());
        assertTrue(messages().get(0).read());
        assertEquals(1, outbox.pendingMemoryCount());
        clock.advance(1);
        assertEquals(1, outbox.dispatchBatch(32));
        assertEquals(0, outbox.pendingMemoryCount());
        clock.advance(100);
        outbox.committedInMemory(outbox.prepare(order, List.of(new CustomerNotifier(inbox))));
        assertEquals(1, messages().size());
        assertTrue(messages().get(0).read());
        assertEquals(START, messages().get(0).createdAt());
    }

    @Test
    void testFailedDispatchUsesIncreasingClockControlledBackoff() throws Exception {
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);

        assertEquals(0, outbox.dispatchBatch(4));
        clock.advance(1);
        assertEquals(1, outbox.dispatchBatch(4));
        clock.advance(1);
        assertEquals(0, outbox.dispatchBatch(4), "Second failure must wait two seconds");
        clock.advance(1);
    }

    @Test
    void testConcurrentDispatchWorkersRespectBatchBoundsAndDrainRemainder() throws Exception {
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);
        for (int i = 0; i < 9; i++) create(i % 3);
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(60);

        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            var results = workers.invokeAll(List.<Callable<Integer>>of(
                    () -> outbox.dispatchBatch(4), () -> outbox.dispatchBatch(4)));
            assertEquals(8, results.get(0).get(5, TimeUnit.SECONDS) + results.get(1).get(5, TimeUnit.SECONDS));
        } finally { workers.shutdownNow(); }
        assertEquals(8, messages().size());
        assertEquals(2, outbox.pendingMemoryCount());
        assertEquals(2, outbox.dispatchBatch(4));
        assertEquals(10, messages().size());
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test
    void testDispatcherRejectsNonpositiveBatchSize() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> outbox.dispatchBatch(0));
    }

    @Test void statusCancellationAndPersistedAssignmentUseTheSameCapturedObserverPath() {
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        managers.orders().addObserver(new CustomerNotifier(inbox));
        managers.orders().addObserver(new RestaurantNotifier(inbox));
        managers.orders().addObserver(new DriverNotifier(inbox));
        Order order = create(0);
        managers.assignDriver(manager, order.getOrderID(), new NearestDriverStrategy());
        int driverId = order.getDriver().getDriverID();
        assertFalse(drivers.findById(driverId).isAvailable());
        managers.advanceOrderStatus(manager, order.getOrderID(), OrderStatus.CONFIRMED);
        assertTrue(messages().stream().anyMatch(n -> n.id().endsWith("/PENDING/" + driverId)));
        assertTrue(messages().stream().anyMatch(n -> n.id().endsWith("/CONFIRMED/" + driverId)));
        assertEquals(2, inbox.findForRecipient("driver:" + driverId).size());
        Order pending = create(1);
        managers.assignDriver(manager, pending.getOrderID(), new NearestDriverStrategy());
        int secondDriverId = pending.getDriver().getDriverID();
        managers.cancelOrder(manager, pending.getOrderID());
        assertTrue(drivers.findById(secondDriverId).isAvailable());
        assertTrue(messages().stream().anyMatch(n -> n.id().equals("customer:outboxcustomer/" + pending.getOrderID()
                + "/CANCELLED/" + secondDriverId)));
    }

    @Test void dispatchFailureAfterPersistedAssignmentDoesNotReleaseDriver() {
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        managers.orders().addObserver(new CustomerNotifier(inbox));
        Order order = create(0);
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        assertDoesNotThrow(() -> managers.assignDriver(manager, order.getOrderID(), new NearestDriverStrategy()));
        int driverId = order.getDriver().getDriverID();
        assertFalse(drivers.findById(driverId).isAvailable());
        assertEquals(1, outbox.pendingMemoryCount());
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(1);
        outbox.dispatchBatch(32);
        assertFalse(drivers.findById(driverId).isAvailable());
        assertEquals(2, messages().size());
    }

    @Test void committedCheckoutRetryReturnsOriginalOrderWhileNotificationDeliveryIsOffline() {
        CustomerServices customers = new CustomerServices(restaurants, orders, new UserRepository(false), drivers);
        customers.orders().addObserver(new CustomerNotifier(inbox));
        AtomicInteger creations = new AtomicInteger();
        customers.orders().addObserver(o -> creations.incrementAndGet());
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        var cart = new ShoppingCart();
        var restaurant = restaurants.findById(1);
        cart.add(restaurant, restaurant.getMenu().get(0), 2);
        var snapshot = cart.checkoutSnapshot("Nablus");
        Order first = customers.checkout(customer, snapshot, "Nablus");
        Order retry = customers.checkout(customer, snapshot, "Nablus");
        assertSame(first, retry);
        assertEquals(2, orders.getAllOrders().size());
        assertEquals(1, creations.get());
        assertEquals(1, outbox.pendingMemoryCount());
        assertEquals(snapshot.submissionId(), cart.currentSubmissionId());
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(1);
        outbox.dispatchBatch(32);
        assertEquals(1, messages().size());
        assertEquals(1, creations.get());
    }

    @Test void controlledBackendTickDeliversAfterRecoveryWithoutAnotherOrderActionOrInboxRead() {
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> future = mock(ScheduledFuture.class);
        doReturn(future).when(scheduler).scheduleWithFixedDelay(any(Runnable.class), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        NotificationDispatcher worker = new NotificationDispatcher(outbox, scheduler, 2);
        worker.start();
        ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleWithFixedDelay(tick.capture(), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(1);
        tick.getValue().run();
        assertEquals(0, outbox.pendingMemoryCount());
        assertEquals(1, messages().size());
        worker.close();
        verify(future).cancel(false);
        verify(scheduler).shutdown();
    }

    @Test
    void testIsolatedMemoryOutboxCanBeClearedWithoutSharingPendingWork() {
        NotificationOutbox another = new NotificationOutbox(clock, () -> false);
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);

        assertEquals(1, outbox.pendingMemoryCount());
        assertEquals(0, another.pendingMemoryCount());
        outbox.clearMemory();
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test
    void testSharedOrderStorageResetClearsSharedOutbox() {
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());

        NotificationOutbox shared = NotificationOutbox.shared();
        shared.committedInMemory(shared.prepare(new StandardOrder(700, customer, restaurants.findById(1), List.of(), 20, 3, "Nablus"),
                List.of(new CustomerNotifier(inbox))));
        assertEquals(1, shared.pendingMemoryCount());
        OrderRepository.resetSharedStorage();
        assertEquals(0, shared.pendingMemoryCount());
    }

    private class OrderJdbc {
        final Connection conn = mock(Connection.class);
        final PreparedStatement order = mock(PreparedStatement.class), items = mock(PreparedStatement.class);
        final PreparedStatement intent = mock(PreparedStatement.class), driver = mock(PreparedStatement.class);
        OrderJdbc() throws Exception {
            when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
                String sql = inv.getArgument(0);
                if (sql.startsWith("INSERT INTO notification_outbox")) return intent;
                if (sql.startsWith("INSERT INTO orders")) return order;
                if (sql.startsWith("UPDATE orders SET driver_id")) return order;
                if (sql.startsWith("INSERT INTO drivers")) return driver;
                if (sql.contains("order_items")) return items;
                throw new AssertionError("Unexpected order write SQL: " + sql);
            });
            when(order.executeUpdate()).thenReturn(1);
            when(intent.executeUpdate()).thenReturn(1);
            when(driver.executeUpdate()).thenReturn(1);
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }

        Connection forCreation(int id) throws SQLException {
            Connection allocation = mock(Connection.class);
            PreparedStatement next = mock(PreparedStatement.class), exists = mock(PreparedStatement.class);
            ResultSet ids = mock(ResultSet.class), absent = mock(ResultSet.class);
            when(allocation.prepareStatement(
                    "SELECT nextval(pg_get_serial_sequence('orders', 'order_id'))")).thenReturn(next);
            when(allocation.prepareStatement("SELECT 1 FROM orders WHERE order_id = ?")).thenReturn(exists);
            when(next.executeQuery()).thenReturn(ids);
            when(ids.next()).thenReturn(true);
            when(ids.getLong(1)).thenReturn((long) id);
            when(exists.executeQuery()).thenReturn(absent);
            DatabaseConnection.ConnectionSupplier supplier = mock(DatabaseConnection.ConnectionSupplier.class);
            when(supplier.get()).thenReturn(allocation, conn).thenThrow(new SQLException("Unexpected connection request"));
            DatabaseConnection.setConnectionSupplier(supplier);
            return allocation;
        }
    }

    @Test void mockedJdbcAllCreationTypesInsertImmutableIntentsOnTheOrderConnectionBeforeCommit() throws Exception {
        for (int type = 0; type < 3; type++) {
            OrderJdbc jdbc = new OrderJdbc();
            Connection allocation = jdbc.forCreation(100 + type);
            Order order = create(type);
            assertEquals(100 + type, order.getOrderID());
            InOrder transaction = inOrder(allocation, jdbc.conn, jdbc.order, jdbc.intent);
            transaction.verify(allocation).close();
            transaction.verify(jdbc.conn).setAutoCommit(false);
            transaction.verify(jdbc.order).executeUpdate();
            transaction.verify(jdbc.intent).setString(1, "customer:outboxcustomer/" + order.getOrderID() + "/PENDING/none");
            transaction.verify(jdbc.intent).setTimestamp(5, Timestamp.from(START));
            transaction.verify(jdbc.intent).executeUpdate();
            transaction.verify(jdbc.conn).commit();
            transaction.verify(jdbc.conn).close();
            verify(allocation, never()).commit();
            verify(jdbc.conn, never()).prepareStatement(startsWith("INSERT INTO notifications "));
        }
        assertTrue(messages().isEmpty());
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test void mockedJdbcIntentFailureRollsBackOrderAndCannotNotifyOrMutateCache() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
        jdbc.forCreation(100);
        when(jdbc.intent.executeUpdate()).thenThrow(new SQLException("Outbox unavailable"));
        AtomicInteger observers = new AtomicInteger();
        service.addObserver(o -> observers.incrementAndGet());
        List<Order> before = orders.getAllOrders();
        assertThrows(IllegalStateException.class, () -> create(0));
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        assertEquals(before, orders.getAllOrders());
        assertTrue(messages().isEmpty());
        assertEquals(0, outbox.pendingMemoryCount());
        assertEquals(0, observers.get());
    }

    @Test void mockedJdbcLaterIntentFailureRollsBackPreviouslyInsertedIntentAndOrder() throws Exception {
        service.addObserver(new RestaurantNotifier(inbox));
        OrderJdbc jdbc = new OrderJdbc();
        jdbc.forCreation(100);
        when(jdbc.intent.executeUpdate()).thenReturn(1).thenThrow(new SQLException("Second recipient failed"));
        assertThrows(IllegalStateException.class, () -> create(0));
        verify(jdbc.intent, times(2)).executeUpdate();
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        assertEquals(1, orders.getAllOrders().size());
        assertTrue(messages().isEmpty());
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test void mockedJdbcRuntimeIntentFailureAlsoRollsBackInsteadOfCommittingDuringCleanup() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
        Connection allocation = jdbc.forCreation(100);
        when(jdbc.intent.executeUpdate()).thenThrow(new IllegalStateException("Driver wrapper failed"));
        assertThrows(IllegalStateException.class, () -> create(0));
        InOrder transaction = inOrder(allocation, jdbc.conn);
        transaction.verify(allocation).close();
        transaction.verify(jdbc.conn).setAutoCommit(false);
        transaction.verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).setAutoCommit(true);
        transaction.verify(jdbc.conn).close();
        verify(allocation, never()).rollback();
        verify(allocation, never()).commit();
        verify(jdbc.conn, never()).commit();
        assertEquals(1, orders.getAllOrders().size());
        assertTrue(messages().isEmpty());
    }

    @Test void mockedJdbcReleaseIntentFailureKeepsDriverBusyAndOrderOutForDelivery() throws Exception {
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        Order target = create(0);
        managers.assignDriver(manager, target.getOrderID(), new NearestDriverStrategy());
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            managers.advanceOrderStatus(manager, target.getOrderID(), status);
        }
        managers.recordCashPayment(manager, target.getOrderID(), target.getFinalPrice());
        int driverId = target.getDriver().getDriverID();
        int notificationCount = messages().size();
        OrderJdbc jdbc = new OrderJdbc();
        when(jdbc.intent.executeUpdate()).thenThrow(new SQLException("Release intent failed"));
        assertThrows(IllegalStateException.class,
                () -> managers.advanceOrderStatus(manager, target.getOrderID(), OrderStatus.DELIVERED));
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, target.getOrderStatus());
        assertTrue(target.isPaid());
        assertFalse(target.getDriver().isAvailable());
        assertFalse(drivers.findById(driverId).isAvailable());
        assertEquals(notificationCount, messages().size());
    }

    @Test void mockedJdbcOrderFailureNeverAttemptsToEnqueueOrDeliver() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
        jdbc.forCreation(100);
        when(jdbc.order.executeUpdate()).thenThrow(new SQLException("Order write failed"));
        assertThrows(IllegalStateException.class, () -> create(0));
        verify(jdbc.intent, never()).executeUpdate();
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        assertTrue(messages().isEmpty());
    }

    @Test void mockedJdbcAssignmentKeepsDriverFirstThenOrderThenIntentsAndRollsBackAllOnIntentFailure() throws Exception {
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        Order target = create(0);
        OrderJdbc jdbc = new OrderJdbc();
        when(jdbc.intent.executeUpdate()).thenThrow(new SQLException("Intent insert failed"));
        assertThrows(IllegalStateException.class,
                () -> managers.assignDriver(manager, target.getOrderID(), new NearestDriverStrategy()));
        InOrder transaction = inOrder(jdbc.conn, jdbc.driver, jdbc.order, jdbc.intent);
        transaction.verify(jdbc.conn).setAutoCommit(false);
        transaction.verify(jdbc.driver).executeUpdate();
        transaction.verify(jdbc.order).executeUpdate();
        transaction.verify(jdbc.intent).executeUpdate();
        transaction.verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        assertNull(target.getDriver());
        assertTrue(drivers.findById(1).isAvailable());
    }

    @Test void mockedJdbcStatusCancellationAndDeliveryIncludeIntentsAndDoNotDispatchInCaller() throws Exception {
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        Order target = create(0);
        OrderJdbc confirmed = new OrderJdbc();
        service.updateOrderStatus(target.getOrderID(), OrderStatus.CONFIRMED);
        verify(confirmed.intent, atLeastOnce()).setString(1,
                "customer:outboxcustomer/" + target.getOrderID() + "/CONFIRMED/none");

        OrderJdbc creation = new OrderJdbc();
        creation.forCreation(100);
        Order pending = create(1);
        OrderJdbc assignment = new OrderJdbc();
        managers.assignDriver(manager, pending.getOrderID(), new NearestDriverStrategy());
        int driverId = pending.getDriver().getDriverID();
        OrderJdbc cancellation = new OrderJdbc();
        managers.cancelOrder(manager, pending.getOrderID());
        verify(cancellation.intent, atLeastOnce()).setString(1,
                "customer:outboxcustomer/" + pending.getOrderID() + "/CANCELLED/" + driverId);

        for (OrderStatus status : List.of(OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            OrderJdbc transition = new OrderJdbc();
            service.updateOrderStatus(target.getOrderID(), status);
            verify(transition.conn).close();
        }
        OrderJdbc delivery = new OrderJdbc();
        service.updateOrderStatus(target.getOrderID(), OrderStatus.DELIVERED);
        verify(delivery.intent, atLeastOnce()).setString(1,
                "customer:outboxcustomer/" + target.getOrderID() + "/DELIVERED/none");
        for (OrderJdbc transaction : List.of(confirmed, creation, assignment, cancellation, delivery)) {
            verify(transaction.conn, never()).prepareStatement(startsWith("INSERT INTO notifications "));
            verify(transaction.conn).close();
        }
    }

    private class DispatchJdbc {
        final Connection conn = mock(Connection.class);
        final PreparedStatement select = mock(PreparedStatement.class), insert = mock(PreparedStatement.class);
        final PreparedStatement ack = mock(PreparedStatement.class), retry = mock(PreparedStatement.class);
        final ResultSet rows = mock(ResultSet.class);
        final Savepoint savepoint = mock(Savepoint.class);
        final NotificationOutbox databaseOutbox = new NotificationOutbox(clock, () -> true);

        DispatchJdbc() throws Exception {
            when(conn.getAutoCommit()).thenReturn(true);
            when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
                String sql = inv.getArgument(0);
                if (sql.startsWith("SELECT")) return select;
                if (sql.startsWith("INSERT INTO notifications")) return insert;
                if (sql.startsWith("DELETE")) return ack;
                if (sql.startsWith("UPDATE notification_outbox")) return retry;
                throw new AssertionError("Unexpected SQL: " + sql);
            });
            when(conn.setSavepoint()).thenReturn(savepoint);
            when(select.executeQuery()).thenReturn(rows);
            when(rows.getString(1)).thenReturn("customer:outboxcustomer/100/PENDING/none");
            when(rows.getString(2)).thenReturn("customer:outboxcustomer");
            when(rows.getInt(3)).thenReturn(100);
            when(rows.getString(4)).thenReturn("Order #100 is now PENDING.");
            when(rows.getTimestamp(5)).thenReturn(Timestamp.from(START));
            when(insert.executeUpdate()).thenReturn(1);
            when(ack.executeUpdate()).thenReturn(1);
            rewind();
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }

        void rewind() throws Exception {
            when(rows.next()).thenReturn(true, false);
        }
    }

    @Test void mockedJdbcWorkerRecoversPendingIntentWithoutAnotherOrderActionOrInboxRead() throws Exception {
        DispatchJdbc jdbc = new DispatchJdbc();
        when(jdbc.insert.executeUpdate()).thenThrow(new SQLException("Transient failure")).thenReturn(1);
        AtomicInteger delivered = new AtomicInteger();
        Runnable stop = NotificationRepository.shared().subscribe("customer:outboxcustomer", delivered::incrementAndGet);
        try {
            jdbc.databaseOutbox.dispatchBatch(4);
            verify(jdbc.conn).rollback(jdbc.savepoint);
            verify(jdbc.ack, never()).executeUpdate();
            verify(jdbc.retry).setTimestamp(1, Timestamp.from(START.plusSeconds(1)));
            assertEquals(0, delivered.get());
            clock.advance(1);
            jdbc.rewind();
            jdbc.databaseOutbox.dispatchBatch(4);
            assertEquals(1, delivered.get());
            verify(jdbc.insert, times(2)).setTimestamp(5, Timestamp.from(START));
            verify(jdbc.conn, times(2)).commit();
            verify(jdbc.conn, times(2)).prepareStatement(contains("LIMIT ? FOR UPDATE SKIP LOCKED"));
            verify(jdbc.select, times(2)).setInt(2, 4);
            InOrder transaction = inOrder(jdbc.insert, jdbc.ack, jdbc.conn);
            transaction.verify(jdbc.insert, times(2)).executeUpdate();
            transaction.verify(jdbc.ack).executeUpdate();
            transaction.verify(jdbc.conn).commit();
        } finally { stop.run(); }
    }

    @Test void mockedJdbcFreshDispatcherCanLoadPreviouslyCommittedWorkWithoutAnOrderReference() throws Exception {
        DispatchJdbc jdbc = new DispatchJdbc();
        NotificationOutbox restarted = new NotificationOutbox(clock, () -> true);
        assertEquals(1, restarted.dispatchBatch(1));
        verify(jdbc.insert).setString(4, "Order #100 is now PENDING.");
        verify(jdbc.insert).setTimestamp(5, Timestamp.from(START));
        verify(jdbc.ack).executeUpdate();
        verify(jdbc.conn).commit();
    }

    @Test void mockedJdbcAckFailureRetriesIdempotentInsertWithoutAnyReadStateUpdate() throws Exception {
        DispatchJdbc jdbc = new DispatchJdbc();
        when(jdbc.ack.executeUpdate()).thenThrow(new SQLException("Acknowledgement failed")).thenReturn(1);
        jdbc.databaseOutbox.dispatchBatch(1);
        verify(jdbc.conn).rollback(jdbc.savepoint);
        verify(jdbc.retry).executeUpdate();
        clock.advance(1);
        jdbc.rewind();
        when(jdbc.insert.executeUpdate()).thenReturn(0);
        jdbc.databaseOutbox.dispatchBatch(1);
        verify(jdbc.conn, times(2)).prepareStatement(contains("ON CONFLICT (notification_id) DO NOTHING"));
        verify(jdbc.conn, never()).prepareStatement(startsWith("UPDATE notifications"));
        verify(jdbc.ack, times(2)).executeUpdate();
    }

    @Test void dispatcherUsesControlledSchedulerSurvivesTickFailureAndStopsDeterministically() {
        NotificationOutbox store = mock(NotificationOutbox.class);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> future = mock(ScheduledFuture.class);
        doReturn(future).when(scheduler).scheduleWithFixedDelay(any(Runnable.class), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        NotificationDispatcher worker = new NotificationDispatcher(store, scheduler, 2);
        verifyNoInteractions(store, scheduler);
        worker.start();
        worker.start();
        ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleWithFixedDelay(tick.capture(), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        when(store.dispatchBatch(2)).thenThrow(new IllegalStateException("Offline")).thenReturn(0);
        assertDoesNotThrow(() -> tick.getValue().run());
        assertDoesNotThrow(() -> tick.getValue().run());
        verify(store, times(2)).dispatchBatch(2);
        worker.close();
        worker.close();
        tick.getValue().run();
        verify(store, times(2)).dispatchBatch(2);
        verify(future).cancel(false);
        verify(scheduler).shutdown();
        assertThrows(IllegalStateException.class, worker::start);
    }
}