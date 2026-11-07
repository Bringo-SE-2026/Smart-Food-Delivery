package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.ManagerServices;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;


import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DriverCreationTest {
    private final User manager = new User("manager", "pass", Role.Manger);

    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    private static DriverDraft draft(String type, String name) {
        return new DriverDraft(type, name, true, 0, 0, 15, 25, 85, 120);
    }

    private static ManagerServices service(DriverRepository drivers, OrderRepository orders) {
        return new ManagerServices(
                new RestaurantRepository(false), orders, drivers, new UserRepository(false));
    }

    @Test
    void testDriverStoragesKeepGeneratedAndExplicitRecordsIndependent() {
        var a = new DriverRepository(false);
        var b = new DriverRepository(false);

        assertEquals(5, a.createDriver(draft("STANDARD", "A")).getDriverID());
        assertEquals(5, b.createDriver(draft("STANDARD", "B")).getDriverID());

        a.insertDriver(new Driver(500, "Explicit", 0, 0));

        assertEquals(6, b.createDriver(draft("CAR", "Independent")).getDriverID());
        assertNull(b.findById(500));
        assertEquals("Explicit", a.findById(500).getDriverName());
        assertEquals("A", a.findById(5).getDriverName());
        assertEquals("B", b.findById(5).getDriverName());
    }

    @Test
    void testGeneratedDriverIdAdvancesPastExplicitRecord() {
        var drivers = new DriverRepository(false);
        drivers.insertDriver(new Driver(500, "Explicit", 0, 0));

        assertEquals(501, drivers.createDriver(draft("CAR", "After explicit")).getDriverID());
    }

    @Test
    void duplicateExplicitCreationPreservesAllDriverFieldsAndOrderAssignment() {
        var drivers = new DriverRepository(false);
        var orders = new OrderRepository(false);
        Driver original = new ElectricVehicleDriver(50, "Original", 2, 7, 85, 120);
        original.setAvailable(false);
        drivers.insertDriver(original);
        Driver canonical = drivers.findById(50);

        Order assigned = StandardOrder.restoreFromDatabase(
                1000, new User("customer", "pass", Role.Customer),
                new Restaurant(1, "Kitchen", true),
                List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 1)),
                20, 2, "Nablus", canonical, 23, false, OrderStatus.PREPARING);
        orders.saveOrder(assigned);

        assertThrows(IllegalArgumentException.class,
                () -> drivers.insertDriver(new BicycleDriver(50, "Overwrite", 9, 18, 30)));
        assertSame(canonical, drivers.findById(50));
        assertDriver(original, canonical);
        assertSame(canonical, orders.findById(1000).getDriver());
        assertEquals(OrderStatus.PREPARING, assigned.getOrderStatus());
        assertEquals(1, assigned.getOrderItemList().size());
        assertEquals(23, assigned.getFinalPrice());
        assertFalse(canonical.isAvailable());
    }

    @Test
    void concurrentDuplicateExplicitInsertionHasOneWinner() throws Exception {
        var drivers = new DriverRepository();
        var pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> create = () -> {
            start.await();
            try {
                drivers.insertDriver(new Driver(50, "One", 0, 0));
                return true;
            } catch (IllegalArgumentException expected) {
                return false;
            }
        };

        try {
            var a = pool.submit(create);
            var b = pool.submit(create);
            start.countDown();

            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertEquals(5, drivers.getAllDrivers().size());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void everySubtypeAndZeroMetricsArePreservedWithAssignedIds() {
        var drivers = new DriverRepository(false);

        for (String type : List.of("STANDARD", "BICYCLE", "MOTORCYCLE", "CAR", "ELECTRIC")) {
            DriverDraft fields = new DriverDraft(type, "Valid", false, 0, 0, 15, 25, 0, 120);
            Driver saved = drivers.createDriver(fields);

            assertTrue(saved.getDriverID() > 4);
            assertDriver(fields.withId(saved.getDriverID()), saved);
            assertDriver(saved, drivers.findById(saved.getDriverID()));

            saved.setDriverName("Detached return");

            assertEquals("Valid", drivers.findById(saved.getDriverID()).getDriverName());
        }
    }

    @Test
    void validationPrecedesConnectionSequenceOrCacheMutationForEverySubtype() {
        var drivers = new DriverRepository(false);
        Driver before = DriverRepository.copyDriver(drivers.findById(1));
        DatabaseConnection.setConnectionSupplier(() -> {
            throw new AssertionError("No connection before validation");
        });

        List<DriverDraft> bad = new ArrayList<>();
        for (String type : List.of("STANDARD", "BICYCLE", "MOTORCYCLE", "CAR", "ELECTRIC")) {
            for (double value : new double[]{
                    -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                bad.add(new DriverDraft(type, "Bad", true, value, 0, 15, 25, 85, 120));
                bad.add(new DriverDraft(type, "Bad", true, 0, value, 15, 25, 85, 120));
            }
            for (String name : Arrays.asList(null, "", "  ")) {
                bad.add(new DriverDraft(type, name, true, 0, 0, 15, 25, 85, 120));
            }
        }

        bad.add(new DriverDraft("BICYCLE", "Bad", true, 0, 0, 0, 25, 85, 120));
        bad.add(new DriverDraft("MOTORCYCLE", "Bad", true, 0, 0, Double.NaN, 25, 85, 120));
        bad.add(new DriverDraft("CAR", "Bad", true, 0, 0, 15, 0, 85, 120));
        bad.add(new DriverDraft("ELECTRIC", "Bad", true, 0, 0, 15, 25, 101, 120));
        bad.add(new DriverDraft(
                "ELECTRIC", "Bad", true, 0, 0, 15, 25, 85, Double.POSITIVE_INFINITY));

        for (DriverDraft fields : bad) {
            assertThrows(IllegalArgumentException.class, () -> drivers.createDriver(fields));
        }
        for (Driver incomplete : List.of(
                new Driver(), new BicycleDriver(), new MotorcycleDriver(),
                new CarDriver(), new ElectricVehicleDriver())) {
            assertThrows(IllegalArgumentException.class, () -> drivers.insertDriver(incomplete));
        }

        assertThrows(IllegalArgumentException.class, () -> drivers.createDriver(null));
        assertThrows(IllegalArgumentException.class, () -> drivers.insertDriver(null));
        assertDriver(before, drivers.findById(1));
        assertEquals(4, drivers.getAllDrivers().size());
    }

    @Test
    void memoryExhaustionDoesNotWrapOrChangeExistingData() {
        var drivers = new DriverRepository(false);
        drivers.insertDriver(new Driver(Integer.MAX_VALUE, "Last", 0, 0));

        var failure = assertThrows(IllegalStateException.class,
                () -> drivers.createDriver(draft("CAR", "Overflow")));

        assertEquals("Driver ID space exhausted.", failure.getMessage());
        assertEquals(5, drivers.getAllDrivers().size());
        assertEquals("Last", drivers.findById(Integer.MAX_VALUE).getDriverName());
    }

    @Test
    void testDriverCreationAndEditRequireManagerAuthorization() {
        var drivers = new DriverRepository(false);
        var service = service(drivers, new OrderRepository(false));

        assertThrows(SecurityException.class,
                () -> service.createDriver(
                        new User("customer", "pass", Role.Customer), draft("CAR", "Blocked")));
    }

    @Test
    void testManagerCreationAllocatesDriverId() {
        var drivers = new DriverRepository(false);
        var service = service(drivers, new OrderRepository(false));

        Driver created = service.createDriver(manager, draft("CAR", "Created"));

        assertEquals(5, created.getDriverID());
        assertEquals(5, drivers.getAllDrivers().size());
    }

    private static final class Jdbc implements AutoCloseable {
        final Connection conn = mock(Connection.class);
        final PreparedStatement sequence = mock(PreparedStatement.class), exists = mock(PreparedStatement.class),
                insert = mock(PreparedStatement.class), update = mock(PreparedStatement.class),
                lockCreation = mock(PreparedStatement.class), lockDriver = mock(PreparedStatement.class),
                active = mock(PreparedStatement.class);
        final ResultSet value = mock(ResultSet.class), occupied = mock(ResultSet.class),
                locked = mock(ResultSet.class), reserved = mock(ResultSet.class),
                activeRows = mock(ResultSet.class);
        final List<String> sql = new ArrayList<>();

        Jdbc() throws SQLException {
            when(conn.getAutoCommit()).thenReturn(true);
            when(conn.prepareStatement(anyString())).thenAnswer(call -> {
                String query = call.getArgument(0);
                sql.add(query);
                if (query.contains("pg_advisory")) return lockCreation;
                if (query.contains("nextval")) return sequence;
                if (query.startsWith("SELECT 1 FROM drivers")) return exists;
                if (query.contains("FOR UPDATE")) return lockDriver;
                if (query.startsWith("SELECT 1 FROM orders")) return active;
                if (query.startsWith("UPDATE drivers")) return update;
                if (query.startsWith("INSERT INTO drivers") && !query.contains("ON CONFLICT")) return insert;
                throw new AssertionError("Unexpected SQL: " + query);
            });
            when(lockCreation.executeQuery()).thenReturn(reserved);
            when(sequence.executeQuery()).thenReturn(value);
            when(value.next()).thenReturn(true);
            when(value.getLong(1)).thenReturn(50L);
            when(exists.executeQuery()).thenReturn(occupied);
            when(occupied.next()).thenReturn(false);
            when(lockDriver.executeQuery()).thenReturn(locked);
            when(locked.next()).thenReturn(true);
            when(active.executeQuery()).thenReturn(activeRows);
            when(activeRows.next()).thenReturn(false);
            when(insert.executeUpdate()).thenReturn(1);
            when(update.executeUpdate()).thenReturn(1);
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }

        public void close() {
            DatabaseConnection.resetConnectionState();
        }
    }

    @Test
    void mockedJdbcAllocatesOwnedSequenceAndStrictInsertCommitsBeforeCache() throws Exception {
        var drivers = new DriverRepository(false);
        try (Jdbc db = new Jdbc()) {
            doAnswer(call -> {
                assertNull(drivers.findById(50));
                return null;
            }).when(db.conn).commit();

            Driver saved = drivers.createDriver(draft("ELECTRIC", "Generated"));

            assertEquals(50, saved.getDriverID());
            assertDriver(saved, drivers.findById(50));
            var order = inOrder(db.conn, db.lockCreation, db.sequence, db.insert);
            order.verify(db.conn).setAutoCommit(false);
            order.verify(db.lockCreation).executeQuery();
            order.verify(db.sequence).executeQuery();
            order.verify(db.insert).executeUpdate();
            order.verify(db.conn).commit();

            assertTrue(db.sql.contains(
                    "SELECT nextval(pg_get_serial_sequence('drivers', 'driver_id'))"));
            assertTrue(db.sql.stream().noneMatch(
                    q -> q.contains("ON CONFLICT") || q.contains("MAX(") || q.contains("setval")));
            verify(db.insert).setString(6, "EV");
            verify(db.insert).setDouble(9, 85);
            verify(db.insert).setDouble(10, 120);
            verify(db.conn, never()).rollback();
        }
    }

    @Test
    void mockedJdbcSkipsExplicitExistingIdsWithoutReseedingOrOverwriting() throws Exception {
        var drivers = new DriverRepository(false);
        Driver original = DriverRepository.copyDriver(drivers.findById(1));
        try (Jdbc db = new Jdbc()) {
            when(db.value.getLong(1)).thenReturn(1L, 4L, 51L);
            when(db.occupied.next()).thenReturn(true, true, false);

            assertEquals(51, drivers.createDriver(draft("CAR", "Free ID")).getDriverID());
            verify(db.sequence, times(3)).executeQuery();
            verify(db.insert).setInt(1, 51);
            assertDriver(original, drivers.findById(1));
        }
    }

    @Test
    void mockedJdbcDuplicateStrictInsertRollsBackAndPreservesFieldsAndAvailability() throws Exception {
        var drivers = new DriverRepository(false);
        Driver before = DriverRepository.copyDriver(drivers.findById(1));
        try (Jdbc db = new Jdbc()) {
            SQLException duplicate = new SQLException("duplicate key", "23505");
            when(db.insert.executeUpdate()).thenThrow(duplicate);

            var failure = assertThrows(IllegalStateException.class,
                    () -> drivers.insertDriver(new CarDriver(1, "Overwrite", 8, 9, 30)));

            assertSame(duplicate, failure.getCause());
            assertDriver(before, drivers.findById(1));
            assertEquals(4, drivers.getAllDrivers().size());
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            verify(db.sequence, never()).executeQuery();
            verify(db.update, never()).executeUpdate();
        }
    }

    @Test
    void mockedJdbcWriteAndCommitFailuresPreserveCacheAndRollbackCauses() throws Exception {
        var drivers = new DriverRepository(false);
        try (Jdbc db = new Jdbc()) {
            SQLException write = new SQLException("write failed");
            when(db.insert.executeUpdate()).thenThrow(write);

            assertSame(write, assertThrows(IllegalStateException.class,
                    () -> drivers.createDriver(draft("CAR", "Failed"))).getCause());
            assertNull(drivers.findById(50));

            doReturn(1).when(db.insert).executeUpdate();
            SQLException commit = new SQLException("commit failed");
            SQLException rollback = new SQLException("rollback failed");
            doThrow(commit).when(db.conn).commit();
            doThrow(rollback).when(db.conn).rollback();

            var failure = assertThrows(IllegalStateException.class,
                    () -> drivers.createDriver(draft("CAR", "Failed")));

            assertSame(commit, failure.getCause());
            assertSame(rollback, commit.getSuppressed()[0]);
            assertNull(drivers.findById(50));
            assertEquals(4, drivers.getAllDrivers().size());
            verify(db.conn, times(2)).rollback();
        }
    }

    @Test
    void mockedJdbcMissingSequenceInvalidValuesAndExhaustionNeverInsert() throws Exception {
        var drivers = new DriverRepository(false);
        try (Jdbc db = new Jdbc()) {
            when(db.value.wasNull()).thenReturn(true);

            var missing = assertThrows(IllegalStateException.class,
                    () -> drivers.createDriver(draft("CAR", "Missing")));
            assertEquals("Driver ID migration is required", missing.getCause().getMessage());

            when(db.value.wasNull()).thenReturn(false);
            for (long id : new long[]{0L, -1L, 2147483648L}) {
                when(db.value.getLong(1)).thenReturn(id);
                assertEquals("Driver ID space exhausted.",
                        assertThrows(IllegalStateException.class,
                                () -> drivers.createDriver(draft("CAR", "Invalid"))).getMessage());
            }

            when(db.sequence.executeQuery()).thenThrow(new SQLException("exhausted", "2200H"));

            assertEquals("Driver ID space exhausted.",
                    assertThrows(IllegalStateException.class,
                            () -> drivers.createDriver(draft("CAR", "Exhausted"))).getMessage());
            verify(db.insert, never()).executeUpdate();
            verify(db.conn, times(5)).rollback();
            verify(db.conn, never()).commit();
            assertEquals(4, drivers.getAllDrivers().size());
        }
    }

    private static void assertDriver(Driver expected, Driver actual) {
        assertNotNull(actual);
        assertEquals(expected.getClass(), actual.getClass());
        assertEquals(expected.getDriverID(), actual.getDriverID());
        assertEquals(expected.getDriverName(), actual.getDriverName());
        assertEquals(expected.getDistance(), actual.getDistance());
        assertEquals(expected.getEtaMinutes(), actual.getEtaMinutes());
        assertEquals(expected.isAvailable(), actual.isAvailable());

        if (expected instanceof BicycleDriver e) {
            assertEquals(e.getMaxDeliveryDistanceKm(),
                    ((BicycleDriver) actual).getMaxDeliveryDistanceKm());
        }
        if (expected instanceof MotorcycleDriver e) {
            assertEquals(e.getMaxDeliveryDistanceKm(),
                    ((MotorcycleDriver) actual).getMaxDeliveryDistanceKm());
        }
        if (expected instanceof CarDriver e) {
            assertEquals(e.getMaxOrderItems(), ((CarDriver) actual).getMaxOrderItems());
        }
        if (expected instanceof ElectricVehicleDriver e) {
            assertEquals(e.getBatteryPercentage(),
                    ((ElectricVehicleDriver) actual).getBatteryPercentage());
            assertEquals(e.getMaxRangeKm(), ((ElectricVehicleDriver) actual).getMaxRangeKm());
        }
    }

    @Test void concurrentSharedCreationAllocatesAndInsertsWithoutCollisions() throws Exception {
        var a = new DriverRepository();
        var b = new DriverRepository();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Driver>> futures = new ArrayList<>();
            for (int i = 0; i < 80; i++) {
                final int n = i;
                futures.add(pool.submit(() -> {
                    start.await();
                    return (n % 2 == 0 ? a : b).createDriver(draft("CAR", "New " + n));
                }));
            }
            start.countDown();
            Set<Integer> ids = new HashSet<>();
            for (Future<Driver> future : futures) {
                Driver saved = future.get(10, TimeUnit.SECONDS);
                assertTrue(saved.getDriverID() > 4);
                assertTrue(ids.add(saved.getDriverID()));
                assertDriver(saved, b.findById(saved.getDriverID()));
            }
            assertEquals(84, a.getAllDrivers().size());
            assertEquals(80, ids.size());
            assertEquals("Adam", a.findById(1).getDriverName());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void testManualDriverEditUpdatesExistingIdentity() {
        var drivers = DriverRepository.createIsolated();
        var service = service(drivers, OrderRepository.createIsolated());
        Driver edited = new BicycleDriver(1, "Edited", 0, 0, 15);
        edited.setAvailable(false);

        assertSame(edited, service.saveDriver(manager, edited));
        assertDriver(edited, drivers.findById(1));
    }

    @Test
    void testManualDriverEditCannotCreateMissingIdentity() {
        var drivers = DriverRepository.createIsolated();
        var service = service(drivers, OrderRepository.createIsolated());

        assertThrows(IllegalArgumentException.class,
                () -> service.saveDriver(manager, new Driver(90, "Missing", 0, 0)));
        assertNull(drivers.findById(90));
        assertEquals(4, drivers.getAllDrivers().size());
    }

    @Test
    void newlyCreatedDriverAssignmentGuardAndAutomaticCancellationReleaseStillWork() {
        var drivers = DriverRepository.createIsolated();
        var orders = OrderRepository.createIsolated();
        var service = service(drivers, orders);
        Driver saved = service.createDriver(manager, draft("BICYCLE", "New nearest"));
        Order assigned = service.assignDriver(manager, 1, new NearestDriverStrategy());

        assertEquals(saved.getDriverID(), assigned.getDriver().getDriverID());
        assertFalse(drivers.findById(saved.getDriverID()).isAvailable());

        Driver available = DriverRepository.copyDriver(drivers.findById(saved.getDriverID()));
        available.setAvailable(true);
        assertThrows(IllegalStateException.class, () -> service.saveDriver(manager, available));

        service.cancelOrder(manager, 1);
        assertEquals(OrderStatus.CANCELLED, assigned.getOrderStatus());
        assertTrue(drivers.findById(saved.getDriverID()).isAvailable());
        assertDoesNotThrow(() -> service.saveDriver(manager, available));
    }

    @Test
    void mockedJdbcManualUpdateLocksThenChecksOrdersAndNeverInserts() throws Exception {
        var drivers = DriverRepository.createIsolated();
        var orders = OrderRepository.createIsolated();
        var service = service(drivers, orders);

        try (Jdbc db = new Jdbc()) {
            Driver edited = new ElectricVehicleDriver(1, "Edited", 2, 3, 85, 120);
            service.saveDriver(manager, edited);

            var order = inOrder(db.conn, db.lockDriver, db.active, db.update);
            order.verify(db.conn).setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            order.verify(db.conn).setAutoCommit(false);
            order.verify(db.lockDriver).executeQuery();
            order.verify(db.active).executeQuery();
            order.verify(db.update).executeUpdate();
            order.verify(db.conn).commit();

            verify(db.update).setInt(10, 1);
            verify(db.update).setString(1, "Edited");
            verify(db.update).setString(5, "EV");
            verify(db.update).setDouble(8, 85);
            verify(db.update).setDouble(9, 120);
            assertTrue(db.sql.stream().noneMatch(q -> q.startsWith("INSERT") || q.contains("nextval")));
            assertSame(edited, drivers.findById(1));
        }
    }

    @Test
    void mockedJdbcMissingRowOrActiveAssignmentRejectsManualEditWithoutCacheMutation() throws Exception {
        var drivers = DriverRepository.createIsolated();
        var service = service(drivers, OrderRepository.createIsolated());
        Driver before = DriverRepository.copyDriver(drivers.findById(1));

        try (Jdbc db = new Jdbc()) {
            when(db.locked.next()).thenReturn(false);
            assertThrows(IllegalArgumentException.class,
                    () -> service.saveDriver(manager, new Driver(99, "Missing", 0, 0)));
            assertNull(drivers.findById(99));

            when(db.locked.next()).thenReturn(true);
            when(db.activeRows.next()).thenReturn(true);
            assertThrows(IllegalStateException.class,
                    () -> service.saveDriver(manager, new Driver(1, "Busy overwrite", 0, 0)));

            assertDriver(before, drivers.findById(1));
            verify(db.update, never()).executeUpdate();
            verify(db.insert, never()).executeUpdate();
            verify(db.conn, times(2)).rollback();
            verify(db.conn, never()).commit();
        }
    }

    @Test
    void memoryCreationAndManualEditsUseTheAssignmentMonitor() {
        var monitored = new DriverRepository(false) {
            @Override
            void cacheDriverInMemory(Driver driver) {
                assertTrue(Thread.holdsLock(DriverRepository.class));
                super.cacheDriverInMemory(driver);
            }
        };

        Driver created = monitored.createDriver(draft("CAR", "Created"));
        monitored.saveDriverManually(
                DriverRepository.copyDriver(created), OrderRepository.createIsolated());
    }

    @Test
    void testDriverSequenceWithoutRowCannotInsertOrPublish() throws Exception {
        var drivers = new DriverRepository(false);
        List<Driver> before = List.copyOf(drivers.getAllDrivers());
        try (Jdbc db = new Jdbc()) {
            when(db.value.next()).thenReturn(false);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> drivers.createDriver(draft("CAR", "No sequence row")));

            assertEquals("Driver sequence returned no value", failure.getCause().getMessage());
            verify(db.exists, never()).executeQuery();
            verify(db.insert, never()).executeUpdate();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertEquals(before, drivers.getAllDrivers());
        }
    }

    @Test
    void testZeroRowDriverInsertRollsBackBeforePublishing() throws Exception {
        var drivers = new DriverRepository(false);
        try (Jdbc db = new Jdbc()) {
            when(db.insert.executeUpdate()).thenReturn(0);
            Driver driver = draft("CAR", "Not inserted").withId(50);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> drivers.insertDriver(driver));

            assertEquals("Driver creation did not insert exactly one row", failure.getCause().getMessage());
            verify(db.insert).executeUpdate();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertNull(drivers.findById(50));
        }
    }

    @Test
    void testZeroRowManualDriverUpdateDoesNotPublishDraft() throws Exception {
        var drivers = new DriverRepository(false);
        Driver before = DriverRepository.copyDriver(drivers.findById(1));
        Driver edited = new BicycleDriver(1, "Edited", 2, 3, 8);
        try (Jdbc db = new Jdbc()) {
            when(db.update.executeUpdate()).thenReturn(0);

            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> drivers.saveDriverManually(edited, new OrderRepository(false)));

            assertEquals("Driver not found.", failure.getMessage());
            verify(db.lockDriver).executeQuery();
            verify(db.update).executeUpdate();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertDriver(before, drivers.findById(1));
        }
    }
}
