package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.ElectricVehicleDriver;
import org.example.fooddelivery.domain.Order;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class ElectricVehicleDriverTest {
    @Test
    void testValidConstructor() {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar",
                8.0, 12.0, 80.0, 100.0);

        assertEquals(80.0, driver.getBatteryPercentage());
        assertEquals(100.0, driver.getMaxRangeKm());
    }
    @Test
    void testZeroMaxRange() {
        assertThrows(IllegalArgumentException.class, () -> new ElectricVehicleDriver(4, "Omar",
                8.0, 12.0, 80.0, 0.0));
    }
    @Test
    void testNegativeMaxRange() {
        assertThrows(IllegalArgumentException.class, () -> new ElectricVehicleDriver(4, "Omar",
                8.0, 12.0, 80.0, -5.0));
    }
    @Test
    void testInfiniteMaxRange() {
        assertThrows(IllegalArgumentException.class, () -> new ElectricVehicleDriver(4, "Omar",
                8.0, 12.0, 80.0, Double.POSITIVE_INFINITY));
    }
    @Test
    void testCanDeliverWithinRemainingRange() {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar",
                8.0, 12.0, 80.0, 100.0);

        Order order = new Order(1, null, null, null,
                0.0, 50.0, "Nablus");

        assertTrue(driver.canDeliver(order));
    }
    @Test
    void testCanDeliverAtRemainingRange() {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar",
                8.0, 12.0, 80.0, 100.0);

        Order order = new Order(1, null, null, null,
                0.0, 80.0, "Nablus");

        assertTrue(driver.canDeliver(order));
    }
    @Test
    void testExceedRemainingRange() {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar"
                , 8.0, 12.0, 80.0, 100.0);

        Order order = new Order(1, null, null, null,
                0.0, 90.0, "Nablus");

        assertFalse(driver.canDeliver(order));
    }
    @Test
    void testZeroDeliveryDistance() {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar", 8.0
                        , 12.0, 80.0, 100.0);

        Order order = new Order(1, null, null, null,
                0.0, 0.0, "Nablus");

        assertFalse(driver.canDeliver(order));
    }
    @Test
    void testNullOrder() {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar", 8.0
                    , 12.0, 80.0, 100.0);

        assertFalse(driver.canDeliver(null));
    }
    @Test
    void testNoArgConstructor() {
        ElectricVehicleDriver driver = new ElectricVehicleDriver();

        assertNotNull(driver);
    }
    @Test
    void testNegativeBatteryPercentage() {
        assertThrows(IllegalArgumentException.class,()->new ElectricVehicleDriver(4, "Omar", 8.0
                , 12.0, -80.0, 100.0));
    }
    @Test
    void testBatteryPercentageAbove100() {
        assertThrows(IllegalArgumentException.class,()->new ElectricVehicleDriver(4, "Omar", 8.0
                , 12.0, 150, 100.0));
    }
    @Test
    void testInfiniteBatteryPercentage()
    {
        assertThrows(IllegalArgumentException.class,()->new ElectricVehicleDriver(4, "Omar", 8.0
                , 12.0, Double.POSITIVE_INFINITY, 100.0));

    }
    @Test
    void testZeroBatteryPercentage()
    {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar", 8.0
                , 12.0, 0.0, 100.0);
        Order order = new Order(1, null, null, null,
                0.0, 10.0, "Nablus");
        assertFalse(driver.canDeliver(order));

    }
    @Test
    void testFullBatteryPercentage()
    {
        ElectricVehicleDriver driver = new ElectricVehicleDriver(4, "Omar", 8.0
                , 12.0, 100, 100.0);
        Order order = new Order(1, null, null, null,
                0.0, 100.0, "Nablus");
        assertTrue(driver.canDeliver(order));
    }
}
