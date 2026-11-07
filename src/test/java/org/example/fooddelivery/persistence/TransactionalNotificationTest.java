package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.*;
import org.example.fooddelivery.service.observer.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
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
                return null;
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

    @Test void mockedJdbcRuntimeIntentFailureAlsoRollsBackInsteadOfCommittingDuringCleanup() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
        when(jdbc.intent.executeUpdate()).thenThrow(new IllegalStateException("Driver wrapper failed"));
        assertThrows(IllegalStateException.class, () -> create(0));
        InOrder transaction = inOrder(jdbc.conn);
        transaction.verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).setAutoCommit(true);
        verify(jdbc.conn, never()).commit();
        assertEquals(1, orders.getAllOrders().size());
        assertTrue(messages().isEmpty());
    }

    @Test
    void testOrderCommitFailureKeepsCacheInboxAndArbitraryObserversUnchanged() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
        SQLException commitFailure = new SQLException("Commit unavailable");
        doThrow(commitFailure).when(jdbc.conn).commit();
        OrderObserver observer = mock(OrderObserver.class);
        service.addObserver(observer);
        List<Order> before = orders.getAllOrders();

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> create(0));

        assertSame(commitFailure, failure.getCause());
        verify(jdbc.intent).executeUpdate();
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).setAutoCommit(true);
        verifyNoInteractions(observer);
        assertEquals(before, orders.getAllOrders());
        assertEquals(0, outbox.pendingMemoryCount());
        assertTrue(messages().isEmpty());
    }

    @Test
    void testFailedRollbackCannotImplicitlyCommitOrderAndIntentsDuringCleanup() throws Exception {
        OrderJdbc jdbc = new OrderJdbc();
        SQLException writeFailure = new SQLException("Intent unavailable");
        SQLException rollbackFailure = new SQLException("Rollback unavailable");
        when(jdbc.intent.executeUpdate()).thenThrow(writeFailure);
        doThrow(rollbackFailure).when(jdbc.conn).rollback();

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> create(0));

        assertSame(writeFailure, failure.getCause());
        assertArrayEquals(new Throwable[]{rollbackFailure}, writeFailure.getSuppressed());
        verify(jdbc.conn, never()).setAutoCommit(true);
        verify(jdbc.conn, never()).commit();
        assertEquals(1, orders.getAllOrders().size());
        assertTrue(messages().isEmpty());
    }

    @Test
    void testCancellationIntentFailureLeavesOrderAndBothDriverReferencesBusy() throws Exception {
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        Order target = create(0);
        managers.assignDriver(manager, target.getOrderID(), new NearestDriverStrategy());
        Driver assigned = target.getDriver();
        int messageCount = messages().size();
        OrderObserver observer = mock(OrderObserver.class);
        service.addObserver(observer);
        OrderJdbc jdbc = new OrderJdbc();
        when(jdbc.intent.executeUpdate()).thenThrow(new SQLException("Intent unavailable"));

        assertThrows(IllegalStateException.class, () -> service.cancelOrder(target.getOrderID()));

        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        verifyNoInteractions(observer);
        assertEquals(OrderStatus.PENDING, target.getOrderStatus());
        assertSame(assigned, target.getDriver());
        assertFalse(assigned.isAvailable());
        assertFalse(drivers.findById(assigned.getDriverID()).isAvailable());
        assertEquals(messageCount, messages().size());
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test
    void testCheckoutReturnsCommittedOrderEvenWhenNotificationDeliveryIsOffline() {
        CustomerServices customers = new CustomerServices(restaurants, orders, new UserRepository(false), drivers);
        orders.addNotificationObserver(new CustomerNotifier(inbox));
        OrderObserver observer = mock(OrderObserver.class);
        customers.orders().addObserver(observer);
        doThrow(new IllegalStateException("Inbox offline")).when(inbox).deliverInMemory(any());
        Restaurant restaurant = restaurants.findById(1);
        ShoppingCart.Snapshot cart = new ShoppingCart.Snapshot(restaurant,
                List.of(new OrderItem(restaurant.getMenu().get(0), 2)), "outbox-checkout");

        Order saved = customers.checkout(customer, cart, "Nablus");

        Order retry = customers.checkout(customer, cart, "Nablus");
        assertSame(saved, retry);
        assertSame(saved, orders.findById(saved.getOrderID()));
        verify(orders, times(1)).insertOrder(saved);
        assertEquals(1, outbox.pendingMemoryCount());
        assertTrue(messages().isEmpty());
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(1);
        outbox.dispatchBatch(32);
        assertEquals(1, messages().size());
        verify(orders, times(1)).insertOrder(saved);
        assertEquals(2, orders.getAllOrders().size());
        Notification delivered = messages().get(0);
        inbox.markRead(delivered.recipient(), List.of(delivered.id()));
        assertSame(saved, customers.checkout(customer, cart, "Nablus"));
        assertEquals(1, messages().size());
        assertTrue(messages().get(0).read());
        assertEquals(delivered.createdAt(), messages().get(0).createdAt());
        assertEquals(0, outbox.dispatchBatch(32));
        verify(observer, times(1)).update(saved);
        verify(orders, times(1)).insertOrder(saved);
    }
}