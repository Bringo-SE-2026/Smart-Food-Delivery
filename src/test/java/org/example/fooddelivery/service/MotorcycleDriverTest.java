package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.MotorcycleDriver;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

public class MotorcycleDriverTest {
    @Test
    void testValidConstructor() {
        MotorcycleDriver driver = new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, 15.0);
        assertEquals(15.0, driver.getMaxDeliveryDistanceKm());
    }
    @Test
    void testZeroMaxDistance() {
        assertThrows(IllegalArgumentException.class, () ->
                new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, 0.0));
    }
    @Test
    void testNegativeMaxDistance() {
        assertThrows(IllegalArgumentException.class, () ->
                new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, -2.0));
    }
    @Test
    void testInfiniteMaxDistance() {
        assertThrows(IllegalArgumentException.class, () ->
                new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, Double.POSITIVE_INFINITY));
    }
    @Test
    void testCanDeliverWithinMaxDistance() {
        MotorcycleDriver driver = new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, 15.0);
        Order order = new Order(1, null, null, null,
                0.0, 10.0, "Nablus");
        assertTrue(driver.canDeliver(order));
    }
    @Test
    void testCanDeliverAtMaxDistance() {
        MotorcycleDriver driver = new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, 15.0);
        Order order = new Order(1, null, null, null,
                0.0, 15.0, "Nablus");
        assertTrue(driver.canDeliver(order));
    }
    @Test
    void testExceedMaxDistance() {
        MotorcycleDriver driver = new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, 15.0);
        Order order = new Order(1, null, null, null,
                0.0, 18.0, "Nablus");
        assertFalse(driver.canDeliver(order));
    }
    @Test
    void testZeroDeliveryDistance() {
        MotorcycleDriver driver = new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, 15.0);
        Order order = new Order(1, null, null, null,
                0.0, 0.0, "Nablus");
        assertFalse(driver.canDeliver(order));
    }
    @Test
    void testNullOrder() {
        MotorcycleDriver driver = new MotorcycleDriver(1, "Ahmed", 4.0, 10.0, 15.0);
        assertFalse(driver.canDeliver(null));
    }
    @Test
    void testNoArgConstructor() {
        MotorcycleDriver driver = new MotorcycleDriver();
        assertNotNull(driver);
    }
}
