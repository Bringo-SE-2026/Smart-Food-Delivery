package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.strategy.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DriverSaveValidationTest {
    private static final double[] INVALID = {
            -1, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY
    };

    private DriverRepository drivers;

    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        drivers = new DriverRepository(false);
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    private List<BiFunction<Double, Double, Driver>> constructors() {
        return List.of(
                (d, e) -> new Driver(10, "Valid", d, e),
                (d, e) -> new BicycleDriver(11, "Valid", d, e, 5),
                (d, e) -> new MotorcycleDriver(12, "Valid", d, e, 15),
                (d, e) -> new CarDriver(13, "Valid", d, e, 20),
                (d, e) -> new ElectricVehicleDriver(14, "Valid", d, e, 0, 100)
        );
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
            Driver distance = legacyDriver();
            Driver eta = legacyDriver();
            when(distance.getDistance()).thenReturn(value);
            when(eta.getEtaMinutes()).thenReturn(value);
            invalid.add(distance);
            invalid.add(eta);
        }

        return invalid;
    }

    @Test
    void everyConstructorRejectsNegativeAndNonFiniteDistanceAndEta() {
        for (var constructor : constructors()) {
            for (double invalid : INVALID) {
                assertThrows(IllegalArgumentException.class,
                        () -> constructor.apply(invalid, 1.0));
                assertThrows(IllegalArgumentException.class,
                        () -> constructor.apply(1.0, invalid));
            }
        }
    }

    @Test
    void failedMetricSettersPreservePreviousValuesForEveryType() {
        for (var constructor : constructors()) {
            Driver driver = constructor.apply(2.0, 3.0);

            for (double invalid : INVALID) {
                assertThrows(IllegalArgumentException.class,
                        () -> driver.setDistance(invalid));
                assertThrows(IllegalArgumentException.class,
                        () -> driver.setEtaMinutes(invalid));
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
            assertThrows(IllegalArgumentException.class,
                    () -> new Driver(id, "Valid", 0, 0));
        }
    }

    @Test
    void testInvalidDriverIdSetterPreservesPreviousId() {
        Driver driver = new Driver(1, "Original", 0, 0);

        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> driver.setDriverID(id));
            assertEquals(1, driver.getDriverID());
        }
    }

    @Test
    void testDriverConstructionRejectsBlankNames() {
        for (String name : new String[]{null, "", " \t"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Driver(1, name, 0, 0));
        }
    }

    @Test
    void testInvalidDriverNameSetterPreservesPreviousName() {
        Driver driver = new Driver(1, "Original", 0, 0);

        for (String name : new String[]{null, "", " \t"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> driver.setDriverName(name));
            assertEquals("Original", driver.getDriverName());
        }
    }

    @Test
    void testZeroMetricsPersistForEveryDriverType() {
        for (var constructor : constructors()) {
            Driver zero = constructor.apply(0.0, 0.0);
            drivers.saveDriver(zero);

            assertSame(zero, drivers.findById(zero.getDriverID()));
            assertEquals(0, zero.getDistance());
            assertEquals(0, zero.getEtaMinutes());
        }
    }

    @Test
    void testNoArgDriverCanOnlyPersistAfterCompletingIdentity() {
        Driver loaded = new Driver();

        assertThrows(IllegalArgumentException.class,
                () -> drivers.saveDriver(loaded));

        loaded.setDriverID(30);
        loaded.setDriverName("Loaded");
        loaded.setAvailable(true);
        drivers.saveDriver(loaded);

        assertSame(loaded, drivers.findById(30));
    }

    @Test
    void noArgSubclassesRemainConstructibleButCannotPersistIncompleteLimits() {
        for (Driver incomplete : List.of(
                new BicycleDriver(), new MotorcycleDriver(),
                new CarDriver(), new ElectricVehicleDriver())) {
            incomplete.setDriverID(30);
            incomplete.setDriverName("Incomplete");

            assertThrows(IllegalArgumentException.class,
                    () -> drivers.saveDriver(incomplete));
            assertNull(drivers.findById(30));
        }
    }

    @Test
    void saveDriverRejectsCorruptDataAndLeavesStoredFieldsUnchanged() {
        List<Driver> before = drivers.getAllDrivers();

        for (Driver invalid : corruptDrivers()) {
            assertThrows(IllegalArgumentException.class,
                    () -> drivers.saveDriver(invalid));
            assertEquals(before, drivers.getAllDrivers());

            Driver original = drivers.findById(1);
            assertEquals("Adam", original.getDriverName());
            assertEquals(4, original.getDistance());
            assertEquals(10, original.getEtaMinutes());
            assertTrue(original.isAvailable());
            assertEquals(5,
                    ((BicycleDriver) original).getMaxDeliveryDistanceKm());
        }
    }

    @Test
    void mockedJdbcInvalidSavesNeverAcquireConnectionOrPrepareAWrite() {
        DatabaseConnection.ConnectionSupplier supplier =
                mock(DatabaseConnection.ConnectionSupplier.class);
        DatabaseConnection.setConnectionSupplier(supplier);

        for (Driver invalid : corruptDrivers()) {
            assertThrows(IllegalArgumentException.class,
                    () -> drivers.saveDriver(invalid));
        }

        verifyNoInteractions(supplier);
    }

    @Test
    void mockedJdbcValidZeroMetricsAreWrittenUnchanged() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement write = mock(PreparedStatement.class);
        when(conn.prepareStatement(anyString())).thenReturn(write);
        DatabaseConnection.setConnectionSupplier(() -> conn);

        Driver zero = new Driver(30, "Zero", 0, 0);
        drivers.saveDriver(zero);

        verify(write).setDouble(4, 0);
        verify(write).setDouble(5, 0);
        verify(write).executeUpdate();
        assertSame(zero, drivers.findById(30));
    }

    @Test
    void strategiesSkipInvalidMetricsFromMocksAndAcceptAvailableZeroMetrics() {
        for (DriverSelectionStrategy strategy : List.of(
                new NearestDriverStrategy(), new FastestDriverStrategy())) {
            for (double value : INVALID) {
                Driver invalid = legacyDriver();
                when(invalid.getDistance()).thenReturn(value);
                when(invalid.getEtaMinutes()).thenReturn(value);

                Driver zero = new Driver(2, "Zero", 0, 0);
                Driver positive = new Driver(3, "Positive", 2, 3);

                assertNull(strategy.selectDriver(Arrays.asList(null, invalid)));
                assertSame(zero,
                        strategy.selectDriver(List.of(invalid, positive, zero)));

                zero.setAvailable(false);

                assertSame(positive,
                        strategy.selectDriver(List.of(invalid, zero, positive)));
            }
        }
    }
}