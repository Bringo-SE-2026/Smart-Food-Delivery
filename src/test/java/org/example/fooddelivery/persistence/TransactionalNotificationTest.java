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

class TransactionalNotificationTest {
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
        OrderRepository.resetSharedStorage();
        clock = new MutableClock();
        outbox = new NotificationOutbox(clock, () -> false);
        inbox = spy(new NotificationRepository(true));
        orders = spy(new OrderRepository(false, outbox));
        drivers = spy(new DriverRepository(false));
        restaurants = new RestaurantRepository(false);
        service = new OrderService(orders, drivers);
        service.addObserver(new CustomerNotifier(inbox));
        customer.setAddress("Nablus");
    }
    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
        OrderRepository.resetSharedStorage();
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
    private List<Notification> messages() { return inbox.findForRecipient("customer:outboxcustomer"); }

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

    // These JDBC mocks verify transaction boundaries and SQL, not real PostgreSQL durability/concurrency.
    private class OrderJdbc {
        final Connection conn = mock(Connection.class);
        final PreparedStatement order = mock(PreparedStatement.class), items = mock(PreparedStatement.class);
        final PreparedStatement intent = mock(PreparedStatement.class), driver = mock(PreparedStatement.class);
        final PreparedStatement next = mock(PreparedStatement.class), exists = mock(PreparedStatement.class);
        final ResultSet ids = mock(ResultSet.class), absent = mock(ResultSet.class);
        final AtomicInteger nextId = new AtomicInteger(100);
        OrderJdbc() throws Exception {
            doNothing().when(orders).syncFromDatabase();
            doNothing().when(drivers).syncFromDatabase();
            when(conn.getAutoCommit()).thenReturn(true);
            when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
                String sql = inv.getArgument(0);
                if (sql.startsWith("INSERT INTO notification_outbox")) return intent;
                if (sql.startsWith("INSERT INTO orders") || sql.startsWith("UPDATE orders SET driver_id")) return order;
                if (sql.startsWith("INSERT INTO drivers")) return driver;
                if (sql.contains("order_items")) return items;
                if (sql.contains("nextval")) return next;
                if (sql.startsWith("SELECT 1 FROM orders")) return exists;
                return null; // Existing sync methods preserve local fixtures when no mocked result set is supplied.
            });
            when(order.executeUpdate()).thenReturn(1);
            when(intent.executeUpdate()).thenReturn(1);
            when(driver.executeUpdate()).thenReturn(1);
            when(next.executeQuery()).thenReturn(ids);
            when(ids.next()).thenReturn(true);
            when(ids.getLong(1)).thenAnswer(inv -> (long) nextId.getAndIncrement());
            when(exists.executeQuery()).thenReturn(absent);
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }
    }

    @Test void mockedJdbcAllCreationTypesInsertImmutableIntentsOnTheOrderConnectionBeforeCommit() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
        for (int type = 0; type < 3; type++) {
            clearInvocations(jdbc.conn, jdbc.order, jdbc.intent);
            Order order = create(type);
            InOrder transaction = inOrder(jdbc.conn, jdbc.order, jdbc.intent);
            transaction.verify(jdbc.conn).setAutoCommit(false);
            transaction.verify(jdbc.order).executeUpdate();
            transaction.verify(jdbc.intent).setString(1, "customer:outboxcustomer/" + order.getOrderID() + "/PENDING/none");
            transaction.verify(jdbc.intent).setTimestamp(5, Timestamp.from(START));
            transaction.verify(jdbc.intent).executeUpdate();
            transaction.verify(jdbc.conn).commit();
            verify(jdbc.conn, never()).prepareStatement(startsWith("INSERT INTO notifications "));
        }
        assertTrue(messages().isEmpty());
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test void mockedJdbcIntentFailureRollsBackOrderAndCannotNotifyOrMutateCache() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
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
        OrderJdbc jdbc = new OrderJdbc();
        service.updateOrderStatus(target.getOrderID(), OrderStatus.CONFIRMED);
        verify(jdbc.intent, atLeastOnce()).setString(1, "customer:outboxcustomer/" + target.getOrderID() + "/CONFIRMED/none");
        Order pending = create(1);
        managers.assignDriver(manager, pending.getOrderID(), new NearestDriverStrategy());
        int driverId = pending.getDriver().getDriverID();
        managers.cancelOrder(manager, pending.getOrderID());
        verify(jdbc.intent, atLeastOnce()).setString(1, "customer:outboxcustomer/" + pending.getOrderID() + "/CANCELLED/" + driverId);
        for (OrderStatus status : List.of(OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            service.updateOrderStatus(target.getOrderID(), status);
        }
        service.updateOrderStatus(target.getOrderID(), OrderStatus.DELIVERED);
        verify(jdbc.intent, atLeastOnce()).setString(1, "customer:outboxcustomer/" + target.getOrderID() + "/DELIVERED/none");
        verify(jdbc.conn, never()).prepareStatement(startsWith("INSERT INTO notifications "));
    }

}
