package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class DriverRowMappingBoundaryTest {
    @Test
    void testLegacyBicycleLimitDefaultsOnlyWhenMissingOrNonpositive() {
        for (Double limit : Arrays.asList(null, 0.0, -1.0, 7.0)) {
            BicycleDriver driver = (BicycleDriver) DriverRepository.mapRowToDriver(
                    1, "Driver", true, 0, 0, "BICYCLE", limit, null, null, null);

            assertEquals(limit == null || limit <= 0 ? 5.0 : limit,
                    driver.getMaxDeliveryDistanceKm());
            assertTrue(driver.isAvailable());
        }
    }

    @Test
    void testLegacyMotorcycleLimitDefaultsOnlyWhenMissingOrNonpositive() {
        for (Double limit : Arrays.asList(null, 0.0, -1.0, 17.0)) {
            MotorcycleDriver driver = (MotorcycleDriver) DriverRepository.mapRowToDriver(
                    1, "Driver", false, 0, 0, "MOTORCYCLE", limit, null, null, null);

            assertEquals(limit == null || limit <= 0 ? 15.0 : limit,
                    driver.getMaxDeliveryDistanceKm());
            assertFalse(driver.isAvailable());
        }
    }

    @Test
    void testLegacyCarCapacityDefaultsOnlyWhenMissingOrNonpositive() {
        for (Integer limit : Arrays.asList(null, 0, -1, 25)) {
            CarDriver driver = (CarDriver) DriverRepository.mapRowToDriver(
                    1, "Driver", true, 0, 0, "CAR", null, limit, null, null);

            assertEquals(limit == null || limit <= 0 ? 20 : limit,
                    driver.getMaxOrderItems());
        }
    }

    @Test
    void testLegacyEvBatteryRejectsInvalidValuesByUsingExistingZeroDefault() {
        for (Double battery : Arrays.asList(null, Double.NaN, -1.0, 101.0, 50.0)) {
            ElectricVehicleDriver driver =
                    (ElectricVehicleDriver) DriverRepository.mapRowToDriver(
                            1, "Driver", true, 0, 0,
                            "ELECTRIC", null, null, battery, 100.0);

            assertEquals(battery != null && battery == 50.0 ? 50.0 : 0.0,
                    driver.getBatteryPercentage());
        }
    }

    @Test
    void testLegacyEvRangeUsesExistingDefaultForMissingOrInvalidValues() {
        for (Double range : Arrays.asList(null, Double.NaN, 0.0, -1.0, 150.0)) {
            ElectricVehicleDriver driver =
                    (ElectricVehicleDriver) DriverRepository.mapRowToDriver(
                            1, "Driver", true, 0, 0,
                            "EV", null, null, 50.0, range);

            assertEquals(range != null && range == 150.0 ? 150.0 : 100.0,
                    driver.getMaxRangeKm());
        }
    }

    @Test
    void testUnknownDriverTypeRetainsBaseFieldsWithoutInventingSubtype() {
        for (String type : Arrays.asList(null, "legacy-type")) {
            Driver driver = DriverRepository.mapRowToDriver(
                    9, "Legacy", false, 2, 4, type, null, null, null, null);

            assertEquals(Driver.class, driver.getClass());
            assertEquals(9, driver.getDriverID());
            assertEquals(2, driver.getDistance());
            assertEquals(4, driver.getEtaMinutes());
            assertFalse(driver.isAvailable());
        }

        assertNull(DriverRepository.copyDriver(null));
    }
}