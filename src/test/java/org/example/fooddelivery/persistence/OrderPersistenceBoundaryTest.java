package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderPersistenceBoundaryTest {
    private static final int ORDER_ID = 80;
    private static final LocalDateTime CREATED = LocalDateTime.of(2026, 10, 31, 12, 0);
    private static final String CUSTOMER = "customer:boundary";
    private OrderRepository orders;
    private DriverRepository drivers;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        orders = new OrderRepository(false);
        drivers = new DriverRepository(false);
        orders.addNotificationObserver(new CustomerNotifier(orders.notifications()));
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    private Order restored(Driver driver, OrderStatus status, List<OrderItem> items) {
        return StandardOrder.restoreFromDatabase(ORDER_ID,
                new User("boundary", "test-password", Role.Customer),
                new Restaurant(1, "Kitchen", true), items, 20, 3, "Nablus",
                driver, 25, false, status, CREATED);
    }

    private List<OrderItem> meal() {
        return List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 1));
    }

    private Driver driver(boolean available) {
        Driver driver = DriverRepository.copyDriver(drivers.findById(1));
        driver.setAvailable(available);
        return driver;
    }

    private Order busyOrder() {
        Driver busy = driver(false);
        drivers.saveDriver(busy);
        Order order = restored(busy, OrderStatus.PENDING, meal());
        orders.insertOrder(order);
        return order;
    }

    private Order cancelled(Order original, Driver released) {
        Order copy = original.copy();
        copy.setDriver(released);
        copy.setOrderStatus(OrderStatus.CANCELLED);
        return copy;
    }

    private void assertReleaseRejected(Order order, Driver released, DriverRepository repository) {
        DatabaseConnection.ConnectionSupplier supplier = mock(DatabaseConnection.ConnectionSupplier.class);
        DatabaseConnection.setConnectionSupplier(supplier);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> orders.releaseDriverAtomically(order, released, repository));

        assertEquals("A terminal order and its released driver must match.", failure.getMessage());
        verifyNoInteractions(supplier);
    }

    @Test
    void testReleaseRejectsMissingDriverRepositoryBeforeOpeningConnection() {
        Driver released = driver(true);
        Order terminal = restored(released, OrderStatus.CANCELLED, meal());

        assertReleaseRejected(terminal, released, null);
    }

    @Test
    void testReleaseRejectsMissingReleasedDriverBeforeOpeningConnection() {
        Order terminal = restored(driver(true), OrderStatus.CANCELLED, meal());

        assertReleaseRejected(terminal, null, drivers);
    }

    @Test
    void testReleaseRejectsDriverThatRemainsBusyBeforeOpeningConnection() {
        Driver busy = driver(false);
        Order terminal = restored(busy, OrderStatus.CANCELLED, meal());

        assertReleaseRejected(terminal, busy, drivers);
    }

    @Test
    void testReleaseRejectsOrderWithoutDriverBeforeOpeningConnection() {
        Order terminal = restored(null, OrderStatus.CANCELLED, meal());

        assertReleaseRejected(terminal, driver(true), drivers);
    }

    @Test
    void testReleaseRejectsDifferentDriverBeforeOpeningConnection() {
        Order terminal = restored(driver(true), OrderStatus.CANCELLED, meal());
        Driver different = DriverRepository.copyDriver(drivers.findById(2));

        assertReleaseRejected(terminal, different, drivers);
    }

    @Test
    void testReleaseRejectsActiveOrderBeforeOpeningConnection() {
        Driver released = driver(true);
        Order active = restored(released, OrderStatus.READY, meal());

        assertReleaseRejected(active, released, drivers);
    }

    @Test
    void testAssignmentRejectsOrderWithoutDriverBeforeOpeningConnection() {
        assertAssignmentRejected(restored(null, OrderStatus.READY, meal()), driver(false));
    }

    @Test
    void testAssignmentRejectsDifferentDriverBeforeOpeningConnection() {
        Order ready = restored(driver(false), OrderStatus.READY, meal());
        Driver different = DriverRepository.copyDriver(drivers.findById(2));
        different.setAvailable(false);

        assertAssignmentRejected(ready, different);
    }

    private void assertAssignmentRejected(Order order, Driver driver) {
        DatabaseConnection.ConnectionSupplier supplier = mock(DatabaseConnection.ConnectionSupplier.class);
        DatabaseConnection.setConnectionSupplier(supplier);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> orders.assignDriverAtomically(order, driver, drivers));

        assertEquals("Order and driver assignment must match.", failure.getMessage());
        verifyNoInteractions(supplier);
    }

    @Test
    void testAssignmentToPersistedOrderWithColdCacheCommitsWithoutInventingOrderEntry() throws Exception {
        Driver busy = driver(false);
        Order persisted = restored(busy, OrderStatus.READY, meal());
        assertNull(orders.findById(ORDER_ID));
        Jdbc jdbc = new Jdbc();

        orders.assignDriverAtomically(persisted, busy, drivers);

        InOrder write = inOrder(jdbc.driver, jdbc.assignment, jdbc.intent, jdbc.connection);
        write.verify(jdbc.driver).executeUpdate();
        write.verify(jdbc.assignment).setInt(1, busy.getDriverID());
        write.verify(jdbc.assignment).setInt(2, ORDER_ID);
        write.verify(jdbc.assignment).executeUpdate();
        write.verify(jdbc.intent).executeUpdate();
        write.verify(jdbc.connection).commit();
        write.verify(jdbc.connection).close();
        assertNull(orders.findById(ORDER_ID));
        assertFalse(drivers.findById(busy.getDriverID()).isAvailable());
        assertTrue(orders.notifications().findForRecipient(CUSTOMER).isEmpty());
    }

    @Test
    void testZeroRowDriverReleaseRollsBackWithoutSavingTerminalOrder() throws Exception {
        Order pending = busyOrder();
        Driver released = driver(true);
        Order terminal = cancelled(pending, released);
        List<Notification> before = orders.notifications().findForRecipient(CUSTOMER);
        Jdbc jdbc = new Jdbc();
        when(jdbc.driver.executeUpdate()).thenReturn(0);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> orders.releaseDriverAtomically(terminal, released, drivers));

        assertEquals("Driver release did not update one row.", failure.getCause().getMessage());
        verify(jdbc.driver).executeUpdate();
        verifyNoInteractions(jdbc.order, jdbc.intent);
        verify(jdbc.connection, never()).commit();
        verify(jdbc.connection).rollback();
        verify(jdbc.connection).close();
        assertSame(pending, orders.findById(ORDER_ID));
        assertEquals(OrderStatus.PENDING, pending.getOrderStatus());
        assertFalse(drivers.findById(released.getDriverID()).isAvailable());
        assertEquals(before, orders.notifications().findForRecipient(CUSTOMER));
    }

    @Test
    void testReleaseCommitFailurePreservesStateAndCanRetryOnFreshConnection() throws Exception {
        Order pending = busyOrder();
        Driver released = driver(true);
        Order terminal = cancelled(pending, released);
        List<Notification> before = orders.notifications().findForRecipient(CUSTOMER);
        Jdbc first = new Jdbc();
        SQLException commit = new SQLException("Commit unavailable");
        SQLException rollback = new SQLException("Rollback unavailable");
        doThrow(commit).when(first.connection).commit();
        doThrow(rollback).when(first.connection).rollback();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> orders.releaseDriverAtomically(terminal, released, drivers));

        assertSame(commit, failure.getCause());
        assertArrayEquals(new Throwable[]{rollback}, commit.getSuppressed());
        InOrder failed = inOrder(first.driver, first.order, first.intent, first.connection);
        failed.verify(first.driver).executeUpdate();
        failed.verify(first.order).executeUpdate();
        failed.verify(first.intent).executeUpdate();
        failed.verify(first.connection).commit();
        failed.verify(first.connection).rollback();
        failed.verify(first.connection).close();
        verify(first.connection, never()).setAutoCommit(true);
        assertSame(pending, orders.findById(ORDER_ID));
        assertEquals(OrderStatus.PENDING, pending.getOrderStatus());
        assertFalse(pending.getDriver().isAvailable());
        assertFalse(drivers.findById(released.getDriverID()).isAvailable());
        assertEquals(before, orders.notifications().findForRecipient(CUSTOMER));

        Jdbc retry = new Jdbc();
        orders.releaseDriverAtomically(terminal, released, drivers);

        verify(retry.connection).commit();
        verify(retry.connection, never()).rollback();
        verify(retry.connection).close();
        assertSame(pending, orders.findById(ORDER_ID));
        assertEquals(OrderStatus.CANCELLED, pending.getOrderStatus());
        assertTrue(pending.getDriver().isAvailable());
        assertTrue(drivers.findById(released.getDriverID()).isAvailable());
        assertEquals(before, orders.notifications().findForRecipient(CUSTOMER));
    }

    @Test
    void testItemBatchFailureAfterReplacementDeleteRollsBackOrderUpdate() throws Exception {
        Order pending = busyOrder();
        Order update = pending.copy();
        update.setFinalPrice(30);
        List<Notification> before = orders.notifications().findForRecipient(CUSTOMER);
        Jdbc jdbc = new Jdbc();
        SQLException failure = new SQLException("Could not replace items");
        when(jdbc.items.executeBatch()).thenThrow(failure);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> orders.saveOrder(update));

        assertSame(failure, error.getCause());
        InOrder writes = inOrder(jdbc.order, jdbc.deleteItems, jdbc.items, jdbc.connection);
        writes.verify(jdbc.order).executeUpdate();
        writes.verify(jdbc.deleteItems).executeUpdate();
        writes.verify(jdbc.items).executeBatch();
        writes.verify(jdbc.connection).rollback();
        writes.verify(jdbc.connection).close();
        verify(jdbc.connection, never()).commit();
        verifyNoInteractions(jdbc.intent);
        assertSame(pending, orders.findById(ORDER_ID));
        assertEquals(25, pending.getFinalPrice());
        assertEquals(1, pending.getOrderItemList().size());
        assertEquals(before, orders.notifications().findForRecipient(CUSTOMER));
    }

    @Test
    void testWriteOfHistoricalOrderWithNullItemsDoesNotReplaceItemRows() throws Exception {
        Order historical = restored(null, OrderStatus.DELIVERED, null);
        Jdbc jdbc = new Jdbc();

        orders.saveOrder(historical);

        verify(jdbc.order).setString(10, "DELIVERED");
        verify(jdbc.order).executeUpdate();
        verifyNoInteractions(jdbc.deleteItems, jdbc.items);
        verify(jdbc.connection).commit();
        assertSame(historical, orders.findById(ORDER_ID));
    }

    @Test
    void testMissingRestaurantForeignKeyBindsNullAndLeavesCacheUntouchedOnRejection() throws Exception {
        Order incomplete = new StandardOrder(ORDER_ID, new User("boundary", "test-password", Role.Customer),
                null, meal(), 20, 3, "Nablus");
        Jdbc jdbc = new Jdbc();
        SQLException constraint = new SQLException("Restaurant ID required", "23502");
        when(jdbc.order.executeUpdate()).thenThrow(constraint);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> orders.insertOrder(incomplete));

        assertSame(constraint, failure.getCause());
        verify(jdbc.order).setNull(3, Types.INTEGER);
        verifyNoInteractions(jdbc.items, jdbc.intent);
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
        assertNull(orders.findById(ORDER_ID));
    }

    @Test
    void testSequenceWithoutResultClosesConnectionAndRejectsAllocation() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement next = mock(PreparedStatement.class);
        PreparedStatement exists = mock(PreparedStatement.class);
        ResultSet values = mock(ResultSet.class);
        when(connection.prepareStatement("SELECT nextval(pg_get_serial_sequence('orders', 'order_id'))"))
                .thenReturn(next);
        when(connection.prepareStatement("SELECT 1 FROM orders WHERE order_id = ?")).thenReturn(exists);
        when(next.executeQuery()).thenReturn(values);
        when(values.next()).thenReturn(false);
        DatabaseConnection.setConnectionSupplier(() -> connection);

        IllegalStateException failure = assertThrows(IllegalStateException.class, orders::allocateOrderId);

        assertEquals("Order sequence returned no ID", failure.getCause().getMessage());
        verify(exists, never()).executeQuery();
        verify(exists).close();
        verify(values).close();
        verify(connection).close();
    }

    @Test
    void testZeroRowOrderSaveRollsBackBeforeItemsIntentsOrCacheChanges() throws Exception {
        Order pending = busyOrder();
        Order update = pending.copy();
        update.setFinalPrice(30);
        List<Notification> before = orders.notifications().findForRecipient(CUSTOMER);
        Jdbc jdbc = new Jdbc();
        when(jdbc.order.executeUpdate()).thenReturn(0);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> orders.saveOrder(update));

        assertInstanceOf(SQLException.class, failure.getCause());
        assertEquals("Order save did not affect exactly one row.", failure.getCause().getMessage());
        InOrder transaction = inOrder(jdbc.order, jdbc.connection);
        transaction.verify(jdbc.order).executeUpdate();
        transaction.verify(jdbc.connection).rollback();
        transaction.verify(jdbc.connection).close();
        verifyNoInteractions(jdbc.deleteItems, jdbc.items, jdbc.intent);
        verify(jdbc.connection, never()).commit();
        assertSame(pending, orders.findById(ORDER_ID));
        assertEquals(25, pending.getFinalPrice());
        assertEquals(before, orders.notifications().findForRecipient(CUSTOMER));
    }

    @Test
    void testZeroRowTerminalOrderSaveRollsBackDriverRelease() throws Exception {
        Order pending = busyOrder();
        Driver released = driver(true);
        Order terminal = cancelled(pending, released);
        List<Notification> before = orders.notifications().findForRecipient(CUSTOMER);
        Jdbc jdbc = new Jdbc();
        when(jdbc.order.executeUpdate()).thenReturn(0);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> orders.releaseDriverAtomically(terminal, released, drivers));

        assertInstanceOf(SQLException.class, failure.getCause());
        assertEquals("Order save did not affect exactly one row.", failure.getCause().getMessage());
        InOrder transaction = inOrder(jdbc.driver, jdbc.order, jdbc.connection);
        transaction.verify(jdbc.driver).executeUpdate();
        transaction.verify(jdbc.order).executeUpdate();
        transaction.verify(jdbc.connection).rollback();
        transaction.verify(jdbc.connection).close();
        verifyNoInteractions(jdbc.deleteItems, jdbc.items, jdbc.intent);
        verify(jdbc.connection, never()).commit();
        assertSame(pending, orders.findById(ORDER_ID));
        assertEquals(OrderStatus.PENDING, pending.getOrderStatus());
        assertFalse(pending.getDriver().isAvailable());
        assertFalse(drivers.findById(released.getDriverID()).isAvailable());
        assertEquals(before, orders.notifications().findForRecipient(CUSTOMER));
    }

    private static final class Jdbc {
        final Connection connection = mock(Connection.class);
        final PreparedStatement order = mock(PreparedStatement.class);
        final PreparedStatement assignment = mock(PreparedStatement.class);
        final PreparedStatement driver = mock(PreparedStatement.class);
        final PreparedStatement deleteItems = mock(PreparedStatement.class);
        final PreparedStatement items = mock(PreparedStatement.class);
        final PreparedStatement intent = mock(PreparedStatement.class);

        Jdbc() throws SQLException {
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                String sql = call.getArgument(0);
                if (sql.startsWith("INSERT INTO orders ")) return order;
                if (sql.startsWith("UPDATE orders SET driver_id")) return assignment;
                if (sql.startsWith("INSERT INTO drivers ")) return driver;
                if (sql.startsWith("DELETE FROM order_items ")) return deleteItems;
                if (sql.startsWith("INSERT INTO order_items ")) return items;
                if (sql.startsWith("INSERT INTO notification_outbox ")) return intent;
                throw new AssertionError("Unexpected SQL: " + sql);
            });
            when(order.executeUpdate()).thenReturn(1);
            when(assignment.executeUpdate()).thenReturn(1);
            when(driver.executeUpdate()).thenReturn(1);
            when(deleteItems.executeUpdate()).thenReturn(1);
            when(items.executeBatch()).thenReturn(new int[]{1});
            when(intent.executeUpdate()).thenReturn(1);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }
}
