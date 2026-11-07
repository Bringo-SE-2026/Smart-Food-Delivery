package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.DeliveryService;
import org.example.fooddelivery.service.ManagerServices;
import org.example.fooddelivery.service.strategy.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DriverValidationTest {
    private static final double[] INVALID = {-1, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
    private DriverRepository drivers;
    private OrderRepository orders;
    private ManagerServices managerServices;
    private final User manager = new User("manager", "pass", Role.Manger);

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        drivers = new DriverRepository(false);
        orders = new OrderRepository(false);
        managerServices = new ManagerServices(new RestaurantRepository(false), orders, drivers, new UserRepository(false));
    }

    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    private List<BiFunction<Double, Double, Driver>> constructors() {
        return List.of((d, e) -> new Driver(10, "Valid", d, e),
                (d, e) -> new BicycleDriver(11, "Valid", d, e, 5),
                (d, e) -> new MotorcycleDriver(12, "Valid", d, e, 15),
                (d, e) -> new CarDriver(13, "Valid", d, e, 20),
                (d, e) -> new ElectricVehicleDriver(14, "Valid", d, e, 0, 100));
    }

    private Driver legacyDriver() {
        Driver driver = mock(Driver.class);
        when(driver.getDriverID()).thenReturn(1);
        when(driver.getDriverName()).thenReturn("Replacement");
        when(driver.getDistance()).thenReturn(2.0);
        when(driver.getEtaMinutes()).thenReturn(3.0);
        when(driver.isAvailable()).thenReturn(true);
        return driver;
    }

    private List<Driver> corruptDrivers() {
        List<Driver> invalid = new ArrayList<>();
        for (int id : new int[]{0, -1}) {
            Driver driver = legacyDriver();
            when(driver.getDriverID()).thenReturn(id);
            invalid.add(driver);
        }
        for (String name : new String[]{null, "", "  \t"}) {
            Driver driver = legacyDriver();
            when(driver.getDriverName()).thenReturn(name);
            invalid.add(driver);
        }
        for (double value : INVALID) {
            Driver distance = legacyDriver(), eta = legacyDriver();
            when(distance.getDistance()).thenReturn(value);
            when(eta.getEtaMinutes()).thenReturn(value);
            invalid.add(distance);
            invalid.add(eta);
        }
        return invalid;
    }

    @Test void everyConstructorRejectsNegativeAndNonFiniteDistanceAndEta() {
        for (var constructor : constructors()) {
            for (double invalid : INVALID) {
                assertThrows(IllegalArgumentException.class, () -> constructor.apply(invalid, 1.0));
                assertThrows(IllegalArgumentException.class, () -> constructor.apply(1.0, invalid));
            }
        }
    }

    @Test void failedMetricSettersPreservePreviousValuesForEveryType() {
        for (var constructor : constructors()) {
            Driver driver = constructor.apply(2.0, 3.0);
            for (double invalid : INVALID) {
                assertThrows(IllegalArgumentException.class, () -> driver.setDistance(invalid));
                assertThrows(IllegalArgumentException.class, () -> driver.setEtaMinutes(invalid));
                assertEquals(2, driver.getDistance());
                assertEquals(3, driver.getEtaMinutes());
            }
            driver.setDistance(0);
            driver.setEtaMinutes(0);
            assertEquals(0, driver.getDistance());
            assertEquals(0, driver.getEtaMinutes());
        }
    }

    @Test
    void testDriverConstructionRejectsNonpositiveIds() {
        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class, () -> new Driver(id, "Valid", 0, 0));
        }
    }

    @Test
    void testInvalidDriverIdSetterPreservesPreviousId() {
        Driver driver = new Driver(1, "Original", 0, 0);

        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class, () -> driver.setDriverID(id));
            assertEquals(1, driver.getDriverID());
        }
    }

    @Test
    void testDriverConstructionRejectsBlankNames() {
        for (String name : new String[]{null, "", " \t"}) {
            assertThrows(IllegalArgumentException.class, () -> new Driver(1, name, 0, 0));
        }
    }

    @Test
    void testInvalidDriverNameSetterPreservesPreviousName() {
        Driver driver = new Driver(1, "Original", 0, 0);

        for (String name : new String[]{null, "", " \t"}) {
            assertThrows(IllegalArgumentException.class, () -> driver.setDriverName(name));
            assertEquals("Original", driver.getDriverName());
        }
    }

    @Test
    void testZeroMetricsPersistForEveryDriverType() {
        for (var constructor : constructors()) {
            Driver zero = constructor.apply(0.0, 0.0);
            drivers.insertDriver(zero);
            managerServices.saveDriver(manager, zero);
            assertSame(zero, drivers.findById(zero.getDriverID()));
            assertEquals(0, zero.getDistance());
            assertEquals(0, zero.getEtaMinutes());
        }
    }

    @Test
    void testNoArgDriverCanOnlyPersistAfterCompletingIdentity() {
        Driver loaded = new Driver();

        assertThrows(IllegalArgumentException.class, () -> drivers.saveDriver(loaded));
        loaded.setDriverID(30);
        loaded.setDriverName("Loaded");
        loaded.setAvailable(true);
        drivers.saveDriver(loaded);
        assertSame(loaded, drivers.findById(30));
    }

    @Test void noArgSubclassesRemainConstructibleButCannotPersistIncompleteLimits() {
        for (Driver incomplete : List.of(new BicycleDriver(), new MotorcycleDriver(),
                new CarDriver(), new ElectricVehicleDriver())) {
            incomplete.setDriverID(30);
            incomplete.setDriverName("Incomplete");
            assertThrows(IllegalArgumentException.class, () -> drivers.saveDriver(incomplete));
            assertNull(drivers.findById(30));
        }
    }

    @Test void allMemorySaveBoundariesRejectCorruptDataAndLeaveStoredFieldsUnchanged() {
        List<Driver> before = drivers.getAllDrivers();
        for (Driver invalid : corruptDrivers()) {
            assertThrows(IllegalArgumentException.class, () -> drivers.saveDriver(invalid));
            assertThrows(IllegalArgumentException.class, () -> drivers.saveDriverManually(invalid, orders));
            assertThrows(IllegalArgumentException.class, () -> managerServices.saveDriver(manager, invalid));
            assertThrows(IllegalArgumentException.class, () -> drivers.cacheDriverInMemory(invalid));
            assertEquals(before, drivers.getAllDrivers());
            Driver original = drivers.findById(1);
            assertEquals("Adam", original.getDriverName());
            assertEquals(4, original.getDistance());
            assertEquals(10, original.getEtaMinutes());
            assertTrue(original.isAvailable());
            assertEquals(5, ((BicycleDriver) original).getMaxDeliveryDistanceKm());
        }
    }

    @Test void mockedJdbcInvalidSavesNeverAcquireConnectionOrPrepareAWrite() throws Exception {
        Connection conn = mock(Connection.class);
        DatabaseConnection.ConnectionSupplier supplier = mock(DatabaseConnection.ConnectionSupplier.class);
        DatabaseConnection.setConnectionSupplier(supplier);
        for (Driver invalid : corruptDrivers()) {
            assertThrows(IllegalArgumentException.class, () -> drivers.saveDriver(invalid));
            assertThrows(IllegalArgumentException.class, () -> managerServices.saveDriver(manager, invalid));
            assertThrows(IllegalArgumentException.class,
                    () -> drivers.executeDriverUpsertOnConnection(conn, invalid, true));
        }
        verifyNoInteractions(supplier, conn);
    }
    @Test void mockedJdbcValidZeroMetricsAreWrittenUnchanged() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement write = mock(PreparedStatement.class);
        when(conn.getAutoCommit()).thenReturn(true);
        when(conn.prepareStatement(anyString())).thenReturn(write);
        DatabaseConnection.setConnectionSupplier(() -> conn);
        Driver zero = new Driver(30, "Zero", 0, 0);
        drivers.saveDriver(zero);
        verify(write).setDouble(4, 0);
        verify(write).setDouble(5, 0);
        verify(write).executeUpdate();
        assertSame(zero, drivers.findById(30));
    }

    @Test void strategiesSkipInvalidMetricsFromMocksAndAcceptAvailableZeroMetrics() {
        for (DriverSelectionStrategy strategy : List.of(new NearestDriverStrategy(), new FastestDriverStrategy())) {
            for (double value : INVALID) {
                Driver invalid = legacyDriver();
                when(invalid.getDistance()).thenReturn(value);
                when(invalid.getEtaMinutes()).thenReturn(value);
                Driver zero = new Driver(2, "Zero", 0, 0);
                Driver positive = new Driver(3, "Positive", 2, 3);
                assertNull(strategy.selectDriver(Arrays.asList(null, invalid)));
                assertSame(zero, strategy.selectDriver(List.of(invalid, positive, zero)));
                zero.setAvailable(false);
                assertSame(positive, strategy.selectDriver(List.of(invalid, zero, positive)));
            }
        }
    }

    @Test void deliverySelectionStillFiltersAvailabilityAndTypeEligibility() {
        DriverRepository candidates = mock(DriverRepository.class);
        Driver available = new MotorcycleDriver(1, "Eligible", 2, 3, 10);
        Driver unavailable = new Driver(2, "Busy", 0, 0);
        unavailable.setAvailable(false);
        when(candidates.getAllDrivers()).thenReturn(List.of(
                new BicycleDriver(3, "Short range", 0, 0, 1),
                new CarDriver(4, "Small capacity", 0, 0, 1),
                new ElectricVehicleDriver(5, "Empty battery", 0, 0, 0, 100),
                unavailable, available));
        Order order = new Order(100, null, null,
                List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 2)), 40, 3, "Nablus");
        DeliveryService delivery = new DeliveryService(candidates, new NearestDriverStrategy());
        assertSame(available, delivery.selectEligibleDriver(order, new NearestDriverStrategy()));
        assertSame(available, delivery.selectEligibleDriver(order, new FastestDriverStrategy()));
    }

    @Test void corruptPersistedMetricsAreRejectedForAllDriverTypesRatherThanReplaced() {
        for (String type : List.of("STANDARD", "BICYCLE", "MOTORCYCLE", "CAR", "EV")) {
            for (double invalid : INVALID) {
                assertThrows(IllegalArgumentException.class, () -> DriverRepository.mapRowToDriver(
                        1, "Corrupt", true, invalid, 1, type, 5.0, 20, 80.0, 100.0));
                assertThrows(IllegalArgumentException.class, () -> DriverRepository.mapRowToDriver(
                        1, "Corrupt", true, 1, invalid, type, 5.0, 20, 80.0, 100.0));
            }
        }
    }

    private ResultSet driverRows(boolean orderJoin) throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement rows = mock(PreparedStatement.class), items = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class), empty = mock(ResultSet.class);
        when(conn.getAutoCommit()).thenReturn(true);
        when(conn.prepareStatement(anyString())).thenAnswer(inv ->
                ((String) inv.getArgument(0)).contains("FROM order_items") ? items : rows);
        when(rows.executeQuery()).thenReturn(rs);
        when(items.executeQuery()).thenReturn(empty);
        when(rs.next()).thenReturn(true, false);
        when(rs.getInt("driver_id")).thenReturn(1);
        when(rs.getString("driver_name")).thenReturn("Corrupt");
        when(rs.getString("driver_type")).thenReturn("STANDARD");
        when(rs.getDouble(orderJoin ? "d_dist" : "distance")).thenReturn(2.0);
        when(rs.getDouble(orderJoin ? "d_eta" : "eta_minutes")).thenReturn(3.0);
        DatabaseConnection.setConnectionSupplier(() -> conn);
        return rs;
    }

    @Test void mockedJdbcNullMetricsAreRejectedInBothDriverAndOrderLoadingWithoutCacheReplacement() throws Exception {
        for (boolean orderJoin : new boolean[]{false, true}) {
            for (String column : orderJoin ? List.of("d_dist", "d_eta") : List.of("distance", "eta_minutes")) {
                ResultSet rs = driverRows(orderJoin);
                when(rs.getDouble(column)).thenAnswer(inv -> {
                    when(rs.wasNull()).thenReturn(true);
                    return 0.0;
                });
                List<Driver> beforeDrivers = drivers.getAllDrivers();
                List<Order> beforeOrders = orders.getAllOrders();
                if (orderJoin) assertThrows(IllegalStateException.class, orders::syncFromDatabase);
                else assertThrows(IllegalStateException.class, drivers::syncFromDatabase);
                assertEquals(beforeDrivers, drivers.getAllDrivers());
                assertEquals(beforeOrders, orders.getAllOrders());
            }
        }
    }

    @Test void mockedJdbcNegativeAndNonFiniteMetricsLeaveDriverAndOrderCachesUnchanged() throws Exception {
        for (boolean orderJoin : new boolean[]{false, true}) {
            for (String column : orderJoin ? List.of("d_dist", "d_eta") : List.of("distance", "eta_minutes")) {
                for (double invalid : INVALID) {
                    ResultSet rs = driverRows(orderJoin);
                    when(rs.getDouble(column)).thenReturn(invalid);
                    List<Driver> beforeDrivers = drivers.getAllDrivers();
                    List<Order> beforeOrders = orders.getAllOrders();
                    if (orderJoin) assertThrows(IllegalArgumentException.class, orders::syncFromDatabase);
                    else assertThrows(IllegalArgumentException.class, drivers::syncFromDatabase);
                    assertEquals(beforeDrivers, drivers.getAllDrivers());
                    assertEquals(beforeOrders, orders.getAllOrders());
                }
            }
        }
    }

    @Test
    void invalidDriverInAtomicOrderTransactionRollsBackBeforeAnyWriteOrCacheMutation()
            throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.getAutoCommit()).thenReturn(true);
        DatabaseConnection.setConnectionSupplier(() -> conn);

        Driver invalid = legacyDriver();
        when(invalid.getEtaMinutes()).thenReturn(Double.NaN);

        Order order = new Order(100, null, null, null, 20, 2, "Nablus");
        order.setDriver(invalid);

        List<Driver> beforeDrivers = drivers.getAllDrivers();
        List<Order> beforeOrders = orders.getAllOrders();

        assertThrows(IllegalArgumentException.class,
                () -> orders.assignDriverAtomically(order, invalid, drivers));

        verify(conn).rollback();
        verify(conn, never()).commit();
        verify(conn, never()).prepareStatement(anyString());

        assertEquals(beforeDrivers, drivers.getAllDrivers());
        assertEquals(beforeOrders, orders.getAllOrders());
    }
}