package org.example.fooddelivery.service;

import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;


import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ManualDriverAvailabilityTest {
    private static final String ACTIVE_MESSAGE =
            "This driver is assigned to an active order and cannot be marked available.";

    private final User manager = new User("manager", "pass", Role.Manger);
    private OrderRepository orders;
    private DriverRepository drivers;
    private ManagerServices service;
    private ElectricVehicleDriver original;

    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        DatabaseConnection.clearTemporaryStorage();
        orders = new OrderRepository(false);
        drivers = new DriverRepository(false);
        service = new ManagerServices(
                new RestaurantRepository(false), orders, drivers, new UserRepository(false));

        original = new ElectricVehicleDriver(40, "Original", 3, 7, 85, 120);
        original.setAvailable(false);
        drivers.insertDriver(original);
        original = (ElectricVehicleDriver) drivers.findById(40);
    }

    @AfterEach
    void cleanup() {

        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    private Order order(int id, Driver driver, OrderStatus status) {
        return StandardOrder.restoreFromDatabase(
                id, new User("customer", "pass", Role.Customer),
                new Restaurant(1, "Kitchen", true),
                List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 1)),
                20, 2, "Nablus", driver, 20, false, status);
    }

    private Driver draft(boolean available) {
        Driver edited = new BicycleDriver(40, "Edited", 9, 18, 25);
        edited.setAvailable(available);
        return edited;
    }

    private void assertOriginalUnchanged() {
        assertSame(original, drivers.findById(40));
        assertEquals(ElectricVehicleDriver.class, original.getClass());
        assertEquals(40, original.getDriverID());
        assertEquals("Original", original.getDriverName());
        assertEquals(3, original.getDistance());
        assertEquals(7, original.getEtaMinutes());
        assertFalse(original.isAvailable());
        assertEquals(85, original.getBatteryPercentage());
        assertEquals(120, original.getMaxRangeKm());
    }

    @Test
    void everyNonterminalStatusRejectsDetachedSameIdAndPreservesAllStoredFields() {
        for (OrderStatus status : OrderStatus.values()) {
            if (status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED) continue;

            Driver detachedAssignment = DriverRepository.copyDriver(original);
            assertNotSame(original, detachedAssignment);
            orders.saveOrder(order(100 + status.ordinal(), detachedAssignment, status));

            Driver edited = draft(true);
            assertNotSame(detachedAssignment, edited);

            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> service.saveDriver(manager, edited));

            assertEquals(ACTIVE_MESSAGE, ex.getMessage());
            assertOriginalUnchanged();
        }
    }

    @Test
    void busyPreservingEditsSucceedForAssignedDriver() {
        orders.saveOrder(order(
                100, DriverRepository.copyDriver(original), OrderStatus.PREPARING));
        Driver edited = draft(false);

        assertSame(edited, service.saveDriver(manager, edited));

        BicycleDriver stored = assertInstanceOf(BicycleDriver.class, drivers.findById(40));
        assertEquals("Edited", stored.getDriverName());
        assertEquals(9, stored.getDistance());
        assertEquals(18, stored.getEtaMinutes());
        assertEquals(25, stored.getMaxDeliveryDistanceKm());
        assertFalse(stored.isAvailable());
    }

    @Test
    void unassignedDriverAllowsBothManualAvailabilityValues() {
        service.saveDriver(manager, draft(true));
        assertTrue(drivers.findById(40).isAvailable());

        service.saveDriver(manager, draft(false));
        assertFalse(drivers.findById(40).isAvailable());
    }

    @Test
    void testTerminalAssignmentHistoryAllowsManualAvailability() {
        orders.saveOrder(order(
                100, DriverRepository.copyDriver(original), OrderStatus.DELIVERED));
        orders.saveOrder(order(
                101, DriverRepository.copyDriver(original), OrderStatus.CANCELLED));

        service.saveDriver(manager, draft(true));

        assertTrue(drivers.findById(40).isAvailable());
    }

    @Test
    void testActiveAssignmentBlocksAvailabilityDespiteTerminalHistory() {
        orders.saveOrder(order(
                100, DriverRepository.copyDriver(original), OrderStatus.DELIVERED));
        orders.saveOrder(order(
                101, DriverRepository.copyDriver(original), OrderStatus.CANCELLED));

        service.saveDriver(manager, draft(true));
        service.saveDriver(manager, draft(false));
        orders.saveOrder(order(
                102, DriverRepository.copyDriver(original), OrderStatus.PENDING));

        assertThrows(IllegalStateException.class,
                () -> service.saveDriver(manager, draft(true)));
        assertFalse(drivers.findById(40).isAvailable());
    }

    @Test
    void authorizationStillPrecedesAnyManualWrite() {
        assertThrows(SecurityException.class,
                () -> service.saveDriver(
                        new User("customer", "pass", Role.Customer), draft(true)));
        assertOriginalUnchanged();
    }

    private class Jdbc {
        final Connection conn = mock(Connection.class);
        final PreparedStatement lock = mock(PreparedStatement.class);
        final PreparedStatement active = mock(PreparedStatement.class);
        final PreparedStatement write = mock(PreparedStatement.class);
        final ResultSet locked = mock(ResultSet.class);
        final ResultSet matches = mock(ResultSet.class);

        Jdbc(boolean hasActive) throws SQLException {
            when(conn.getAutoCommit()).thenReturn(true);
            when(conn.prepareStatement(
                    "SELECT driver_id FROM drivers WHERE driver_id = ? FOR UPDATE"))
                    .thenReturn(lock);
            when(conn.prepareStatement(startsWith("SELECT 1 FROM orders")))
                    .thenReturn(active);
            when(conn.prepareStatement(startsWith("UPDATE drivers SET")))
                    .thenReturn(write);
            when(conn.prepareStatement(contains("ON CONFLICT (driver_id) DO UPDATE")))
                    .thenReturn(write);

            when(lock.executeQuery()).thenReturn(locked);
            when(locked.next()).thenReturn(true);
            when(active.executeQuery()).thenReturn(matches);
            when(matches.next()).thenReturn(hasActive);
            when(write.executeUpdate()).thenReturn(1);

            DatabaseConnection.setConnectionSupplier(() -> conn);
        }

        void verifyLockBeforeCheck() throws SQLException {
            InOrder sequence = inOrder(conn, lock, active);
            sequence.verify(conn).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            sequence.verify(conn).setAutoCommit(false);
            verify(conn, never()).prepareStatement(startsWith("INSERT INTO drivers"));
            sequence.verify(lock).setInt(1, 40);
            sequence.verify(lock).executeQuery();
            sequence.verify(active).setInt(1, 40);
            sequence.verify(active).executeQuery();
            verify(conn).prepareStatement(
                    contains("order_status NOT IN ('DELIVERED', 'CANCELLED')"));
        }
    }

    @Test
    void mockedJdbcRejectsPersistedAssignmentEvenWhenOrderCacheHasNone() throws Exception {
        Jdbc jdbc = new Jdbc(true);
        assertTrue(orders.getAllOrders().stream().noneMatch(o -> o.getDriver() != null));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.saveDriver(manager, draft(true)));

        assertEquals(ACTIVE_MESSAGE, ex.getMessage());
        jdbc.verifyLockBeforeCheck();
        verify(jdbc.write, never()).executeUpdate();
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        verify(jdbc.conn, never()).setAutoCommit(true);
        verify(jdbc.conn).close();
        assertOriginalUnchanged();
    }

    @Test
    void mockedJdbcCommitsAfterLockAndFreshOrderCheckDespiteStaleActiveCache() throws Exception {
        orders.saveOrder(order(
                100, DriverRepository.copyDriver(original), OrderStatus.READY));
        Jdbc jdbc = new Jdbc(false);
        Driver edited = draft(true);

        service.saveDriver(manager, edited);

        jdbc.verifyLockBeforeCheck();
        InOrder sequence = inOrder(jdbc.active, jdbc.write, jdbc.conn);
        sequence.verify(jdbc.active).executeQuery();
        sequence.verify(jdbc.write).executeUpdate();
        sequence.verify(jdbc.conn).commit();
        sequence.verify(jdbc.conn).close();
        verify(jdbc.conn, never()).setAutoCommit(true);
        verify(jdbc.conn, never()).rollback();
        assertSame(edited, drivers.findById(40));
    }

    @Test
    void mockedJdbcBusyPreservingEditCommitsWithoutAvailabilityRestriction() throws Exception {
        Jdbc jdbc = new Jdbc(true);
        Driver edited = draft(false);

        service.saveDriver(manager, edited);

        verify(jdbc.lock).executeQuery();
        verify(jdbc.active, never()).executeQuery();
        verify(jdbc.write).executeUpdate();
        verify(jdbc.conn).commit();
        assertSame(edited, drivers.findById(40));
        assertFalse(drivers.findById(40).isAvailable());
    }

    @Test
    void mockedJdbcWriteFailureRollsBackAndLeavesCacheUnchanged() throws Exception {
        Jdbc jdbc = new Jdbc(false);
        when(jdbc.write.executeUpdate()).thenThrow(new SQLException("Write failed"));

        assertThrows(IllegalStateException.class,
                () -> service.saveDriver(manager, draft(true)));

        jdbc.verifyLockBeforeCheck();
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        verify(jdbc.conn, never()).setAutoCommit(true);
        assertOriginalUnchanged();
    }

    @Test
    void testManualEditClosesWithoutImplicitCommitWhenCommitAndRollbackFail() throws Exception {
        Jdbc jdbc = new Jdbc(false);
        SQLException commitFailure = new SQLException("Commit unavailable");
        SQLException rollbackFailure = new SQLException("Rollback unavailable");
        doThrow(commitFailure).when(jdbc.conn).commit();
        doThrow(rollbackFailure).when(jdbc.conn).rollback();

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.saveDriver(manager, draft(true)));

        assertSame(commitFailure, failure.getCause());
        assertArrayEquals(new Throwable[]{rollbackFailure}, commitFailure.getSuppressed());
        assertOriginalUnchanged();
        jdbc.verifyLockBeforeCheck();
        InOrder transaction = inOrder(jdbc.write, jdbc.conn);
        transaction.verify(jdbc.write).executeUpdate();
        transaction.verify(jdbc.conn).commit();
        transaction.verify(jdbc.conn).rollback();
        transaction.verify(jdbc.conn).close();
        verify(jdbc.conn, never()).setAutoCommit(true);
    }

    @Test
    void mockedJdbcMissingRowCannotProceedWithoutLock() throws Exception {
        Jdbc jdbc = new Jdbc(false);
        when(jdbc.locked.next()).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> service.saveDriver(manager, draft(true)));

        verify(jdbc.active, never()).executeQuery();
        verify(jdbc.write, never()).executeUpdate();
        verify(jdbc.conn).rollback();
        assertOriginalUnchanged();
    }

    @Test
    void mockedJdbcManualSaveCannotEstablishANewDriverBeforeLock() throws Exception {
        Jdbc jdbc = new Jdbc(false);
        when(jdbc.locked.next()).thenReturn(false);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> service.saveDriver(manager, new Driver(99, "New", 2, 5)));

        assertEquals("Driver not found.", failure.getMessage());
        verify(jdbc.lock).setInt(1, 99);
        verify(jdbc.lock).executeQuery();
        verify(jdbc.conn, never()).prepareStatement(startsWith("INSERT INTO drivers"));
        verify(jdbc.active, never()).executeQuery();
        verify(jdbc.write, never()).executeUpdate();
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        assertNull(drivers.findById(99));
        assertOriginalUnchanged();
    }

    private ManagerServices services(OrderRepository orderRepo, DriverRepository driverRepo) {
        return new ManagerServices(new RestaurantRepository(false), orderRepo, driverRepo,
                new UserRepository(false));
    }

    @Test void pendingCancellationAutomaticallyReleasesAndHistoricalAssignmentDoesNotBlock() {
        orders.insertOrder(order(100, null, OrderStatus.PENDING));
        Order assigned = service.assignDriver(manager, 100, new NearestDriverStrategy());
        int id = assigned.getDriver().getDriverID();
        assertFalse(drivers.findById(id).isAvailable());
        Driver available = DriverRepository.copyDriver(drivers.findById(id));
        available.setAvailable(true);
        assertThrows(IllegalStateException.class, () -> service.saveDriver(manager, available));
        service.cancelOrder(manager, 100);
        assertEquals(OrderStatus.CANCELLED, orders.findById(100).getOrderStatus());
        assertTrue(drivers.findById(id).isAvailable());
        assertDoesNotThrow(() -> service.saveDriver(manager, available));
    }

    @Test void paidDeliveryAutomaticallyReleasesAndHistoricalAssignmentDoesNotBlock() {
        orders.insertOrder(order(100, null, OrderStatus.PENDING));
        Order assigned = service.assignDriver(manager, 100, new NearestDriverStrategy());
        int id = assigned.getDriver().getDriverID();
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            service.advanceOrderStatus(manager, 100, status);
        }
        service.recordCashPayment(manager, 100, assigned.getFinalPrice());
        service.advanceOrderStatus(manager, 100, OrderStatus.DELIVERED);
        assertTrue(drivers.findById(id).isAvailable());
        assertEquals(OrderStatus.DELIVERED, orders.findById(100).getOrderStatus());
        assertDoesNotThrow(() -> service.saveDriver(manager, DriverRepository.copyDriver(drivers.findById(id))));
    }

    @Test void manualMemoryCheckAndSaveHoldTheAssignmentAndReleaseMonitor() {
        OrderRepository monitoredOrders = new OrderRepository(false) {
            @Override public List<Order> getAllOrders() {
                assertTrue(Thread.holdsLock(DriverRepository.class));
                return super.getAllOrders();
            }
        };
        DriverRepository monitoredDrivers = new DriverRepository(false) {
            @Override public void saveDriver(Driver driver) {
                assertTrue(Thread.holdsLock(DriverRepository.class));
                super.saveDriver(driver);
            }
        };
        ManagerServices monitored = services(monitoredOrders, monitoredDrivers);
        monitoredDrivers.insertDriver(draft(true));
        monitored.saveDriver(manager, draft(true));
        monitoredOrders.insertOrder(order(100, null, OrderStatus.PENDING));
        monitored.assignDriver(manager, 100, new NearestDriverStrategy());
        monitored.cancelOrder(manager, 100);
    }

    @Test
    void sharedOrdersBlockAcrossRepositoryInstancesWhileIsolatedStorageRemainsIndependent() {
        OrderRepository sharedOrders = new OrderRepository();
        DriverRepository sharedDrivers = new DriverRepository();
        sharedDrivers.saveDriver(DriverRepository.copyDriver(original));
        sharedOrders.insertOrder(order(100, DriverRepository.copyDriver(original), OrderStatus.READY));

        ManagerServices anotherShared = services(new OrderRepository(), new DriverRepository());
        assertThrows(IllegalStateException.class,
                () -> anotherShared.saveDriver(manager, draft(true)));
        assertFalse(sharedDrivers.findById(40).isAvailable());

        service.saveDriver(manager, draft(true));
        assertTrue(drivers.findById(40).isAvailable());

        orders.insertOrder(order(100, DriverRepository.copyDriver(original), OrderStatus.PENDING));
        DriverRepository otherIsolatedDrivers = new DriverRepository(false);
        ManagerServices otherIsolated = services(new OrderRepository(false), otherIsolatedDrivers);
        otherIsolatedDrivers.insertDriver(draft(true));
        otherIsolated.saveDriver(manager, draft(true));
        assertTrue(otherIsolatedDrivers.findById(40).isAvailable());

        assertThrows(IllegalStateException.class,
                () -> service.saveDriver(manager, draft(true)));
    }
}