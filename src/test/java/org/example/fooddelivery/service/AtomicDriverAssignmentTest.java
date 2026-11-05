package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AtomicDriverAssignmentTest {
    private OrderRepository orders;
    private DriverRepository drivers;
    private ManagerServices managers;
    private Order target;
    private Driver selected;
    private OrderObserver observer;
    private final User manager = new User("manager", "pass", Role.Manger);
    private static final LocalDateTime CREATED = LocalDateTime.of(2020, 1, 1, 12, 0);

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        orders = spy(new OrderRepository(false));
        drivers = spy(new DriverRepository(false));
        target = stored(90);
        orders.insertOrder(target);
        selected = drivers.findById(1);
        for (Driver driver : drivers.getAllDrivers()) driver.setAvailable(driver == selected);
        managers = new ManagerServices(new RestaurantRepository(false), orders, drivers, new UserRepository(false));
        observer = mock(OrderObserver.class);
        managers.delivery().addObserver(observer);
    }

    @AfterEach
    void tearDown() { DatabaseConnection.resetConnectionState(); }

    private Order stored(int id) {
        return StandardOrder.restoreFromDatabase(id, new User("customer", "pass", Role.Customer),
                new Restaurant(1, "Kitchen", true), List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 2)),
                40, 3, "Nablus", null, 55, false, OrderStatus.READY, CREATED);
    }

    private void assertUnassigned() {
        assertNull(target.getDriver());
        assertTrue(selected.isAvailable());
        assertTrue(drivers.findById(selected.getDriverID()).isAvailable());
        assertEquals(OrderStatus.READY, target.getOrderStatus());
        assertEquals(55, target.getFinalPrice());
        assertFalse(target.isPaid());
        assertEquals(CREATED, target.getCreatedAt());
        verifyNoInteractions(observer);
    }

    private class Jdbc {
        final Connection connection = mock(Connection.class);
        final PreparedStatement driver = mock(PreparedStatement.class), order = mock(PreparedStatement.class);
        final PreparedStatement intent = mock(PreparedStatement.class);
        Jdbc() throws SQLException {
            doNothing().when(orders).syncFromDatabase();
            doNothing().when(drivers).syncFromDatabase();
            when(connection.prepareStatement(startsWith("INSERT INTO drivers"))).thenReturn(driver);
            when(connection.prepareStatement(startsWith("UPDATE orders SET driver_id"))).thenReturn(order);
            when(connection.prepareStatement(startsWith("INSERT INTO notification_outbox"))).thenReturn(intent);
            when(intent.executeUpdate()).thenReturn(1);
            when(driver.executeUpdate()).thenReturn(1);
            when(order.executeUpdate()).thenReturn(1);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    @Test
    void testMockedJdbcAssignmentLocksDriverFirstAndPublishesOnlyAfterCommit() throws Exception {
        Jdbc jdbc = new Jdbc();
        doAnswer(call -> { assertUnassigned(); return null; }).when(jdbc.connection).commit();

        assertSame(target, managers.assignDriver(manager, 90, new NearestDriverStrategy()));

        assertEquals(selected.getDriverID(), target.getDriver().getDriverID());
        assertFalse(selected.isAvailable());
        assertFalse(drivers.findById(selected.getDriverID()).isAvailable());
        assertEquals(55, target.getFinalPrice());
        assertEquals(OrderStatus.READY, target.getOrderStatus());
        assertEquals(CREATED, target.getCreatedAt());
        var calls = inOrder(jdbc.driver, jdbc.order, jdbc.intent, jdbc.connection, observer);
        calls.verify(jdbc.driver).executeUpdate();
        calls.verify(jdbc.order).executeUpdate();
        calls.verify(jdbc.intent, times(3)).executeUpdate();
        calls.verify(jdbc.connection).commit();
        calls.verify(observer).update(target);
        verify(jdbc.connection).prepareStatement(contains("WHERE drivers.is_available = TRUE"));
        verify(jdbc.connection).prepareStatement("UPDATE orders SET driver_id = ? WHERE order_id = ? AND driver_id IS NULL "
                + "AND order_status NOT IN ('DELIVERED', 'CANCELLED')");
        verify(jdbc.connection, never()).prepareStatement(contains("INTO order_items"));
        verify(jdbc.connection, never()).prepareStatement(contains("FROM order_items"));
        verify(drivers, never()).saveDriver(any());
        verify(orders, never()).saveOrder(any());
    }

    @Test
    void testMockedJdbcConcurrentReservationRejectsBeforeOrderWrite() throws Exception {
        Jdbc jdbc = new Jdbc();
        when(jdbc.driver.executeUpdate()).thenReturn(0);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> managers.assignDriver(manager, 90, new NearestDriverStrategy()));

        assertTrue(failure.getMessage().contains("concurrently reserved"));
        assertUnassigned();
        verify(jdbc.connection, never()).prepareStatement(startsWith("UPDATE orders"));
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void testMockedJdbcStaleAssignedOrTerminalOrderRollsBackReservation() throws Exception {
        Jdbc jdbc = new Jdbc();
        when(jdbc.order.executeUpdate()).thenReturn(0);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> managers.assignDriver(manager, 90, new NearestDriverStrategy()));

        assertEquals("Order is no longer eligible for driver assignment.", failure.getMessage());
        assertUnassigned();
        verify(jdbc.driver).executeUpdate();
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void testMockedJdbcWriteFailureRetainsCauseAndSuppressedRollbackFailure() throws Exception {
        Jdbc jdbc = new Jdbc();
        SQLException write = new SQLException("Order write failed"), rollback = new SQLException("Rollback failed");
        when(jdbc.order.executeUpdate()).thenThrow(write);
        doThrow(rollback).when(jdbc.connection).rollback();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> managers.assignDriver(manager, 90, new NearestDriverStrategy()));

        assertSame(write, failure.getCause());
        assertSame(rollback, write.getSuppressed()[0]);
        assertUnassigned();
        verify(jdbc.connection, never()).commit();
        verify(jdbc.connection, never()).setAutoCommit(true);
        verify(jdbc.connection).close();
    }

    @Test
    void testMockedJdbcCommitFailureDoesNotPublishEitherCacheOrNotify() throws Exception {
        Jdbc jdbc = new Jdbc();
        SQLException commit = new SQLException("Commit failed");
        doThrow(commit).when(jdbc.connection).commit();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> managers.assignDriver(manager, 90, new NearestDriverStrategy()));

        assertSame(commit, failure.getCause());
        assertUnassigned();
        verify(jdbc.connection).rollback();
    }

    @Test
    void testFallbackOrderFailureCompensatesReservationBeforeReturningFailure() {
        IllegalStateException failure = new IllegalStateException("Order save failed");
        doThrow(failure).when(orders).saveOrder(any());

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> managers.assignDriver(manager, 90, new NearestDriverStrategy())));

        assertUnassigned();
        verify(drivers, times(2)).saveDriver(any());
    }

    @Test
    void testFailedFallbackCompensationKeepsDriverBusyAndOriginalFailure() {
        IllegalStateException failure = new IllegalStateException("Order save failed");
        IllegalStateException rollback = new IllegalStateException("Release failed");
        doThrow(failure).when(orders).saveOrder(any());
        doCallRealMethod().doThrow(rollback).when(drivers).saveDriver(any());

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> managers.assignDriver(manager, 90, new NearestDriverStrategy())));

        assertSame(rollback, failure.getSuppressed()[0]);
        assertNull(target.getDriver());
        assertFalse(selected.isAvailable());
        assertFalse(drivers.findById(selected.getDriverID()).isAvailable());
        verifyNoInteractions(observer);
    }

    @Test
    void testObserverFailureAfterCommitCannotUndoAssignmentOrStopOtherObservers() throws Exception {
        Jdbc jdbc = new Jdbc();
        doThrow(new IllegalStateException("Observer failed")).when(observer).update(any());
        OrderObserver healthy = mock(OrderObserver.class);
        managers.delivery().addObserver(healthy);

        assertSame(target, managers.assignDriver(manager, 90, new NearestDriverStrategy()));

        assertNotNull(target.getDriver());
        assertFalse(drivers.findById(selected.getDriverID()).isAvailable());
        verify(jdbc.connection).commit();
        verify(jdbc.connection, never()).rollback();
        verify(healthy).update(target);
    }

    @Test
    void testConcurrentMemoryAssignmentsHaveExactlyOneWinner() throws Exception {
        orders.insertOrder(stored(91));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> calls = new ArrayList<>();
            for (int id : List.of(90, 91)) calls.add(pool.submit(() -> {
                start.await();
                try { managers.assignDriver(manager, id, new NearestDriverStrategy()); return true; }
                catch (IllegalStateException unavailable) {
                    assertEquals("No eligible drivers available", unavailable.getMessage());
                    return false;
                }
            }));
            start.countDown();

            int winners = 0;
            for (Future<Boolean> call : calls) if (call.get(10, TimeUnit.SECONDS)) winners++;
            assertEquals(1, winners);
            assertEquals(1, List.of(orders.findById(90), orders.findById(91)).stream()
                    .filter(order -> order.getDriver() != null).count());
            assertFalse(drivers.findById(selected.getDriverID()).isAvailable());
            verify(observer, times(1)).update(any());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void testPersistedAssignmentStillBlocksDetachedManualAvailabilityEdits() {
        managers.assignDriver(manager, 90, new NearestDriverStrategy());
        Driver original = drivers.findById(selected.getDriverID());
        String name = original.getDriverName();
        Driver draft = DriverRepository.copyDriver(original);
        draft.setDriverName("Replacement");
        draft.setAvailable(true);

        assertThrows(IllegalStateException.class, () -> managers.saveDriver(manager, draft));

        assertSame(original, drivers.findById(original.getDriverID()));
        assertEquals(name, original.getDriverName());
        assertFalse(original.isAvailable());
        assertEquals(original.getDriverID(), target.getDriver().getDriverID());
    }

    @Test
    void testTerminalDirectAssignmentCannotReserveADriverOrNotify() {
        Order terminal = StandardOrder.restoreFromDatabase(100, null, null, List.of(), 40, 3,
                "Nablus", null, 55, true, OrderStatus.DELIVERED, CREATED);
        DeliveryService delivery = new DeliveryService(drivers, new NearestDriverStrategy());
        delivery.addObserver(observer);

        assertThrows(IllegalStateException.class, () -> delivery.assignDriver(terminal));

        assertNull(terminal.getDriver());
        assertTrue(selected.isAvailable());
        verifyNoInteractions(observer);
    }
}
