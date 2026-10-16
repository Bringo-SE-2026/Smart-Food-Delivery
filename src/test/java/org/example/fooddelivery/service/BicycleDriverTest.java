package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.BicycleDriver;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

public class BicycleDriverTest {
@Test
void testValidConstructor()
{
    BicycleDriver driver = new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0);
    assertEquals(5.0,driver.getMaxDeliveryDistanceKm());
}
@Test
void testZeroMaxDistance()
{
    assertThrows(IllegalArgumentException.class,()->
            new BicycleDriver(1, "Adam", 4.0, 10.0, 0.0));
}
@Test
void testNegativeMaxDistance()
{
    assertThrows(IllegalArgumentException.class,()->
            new BicycleDriver(1, "Adam", 4.0, 10.0, -2.0));
}
    @Test
    void testInfiniteMaxDistance()
    {
        assertThrows(IllegalArgumentException.class,()->
                new BicycleDriver(1, "Adam", 4.0, 10.0, Double.POSITIVE_INFINITY));
    }
    @Test
    void testCanDeliverWithinMaxDistance() {
        BicycleDriver driver = new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0);
        Order order = new Order(1, null, null, null,
                0.0, 3.0, "Nablus");
        assertTrue(driver.canDeliver(order));
    }
    @Test
    void testCanDeliverAtMaxDistance() {
        BicycleDriver driver = new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0);
        Order order = new Order(1, null, null, null,
                0.0, 5.0, "Nablus");
        assertTrue(driver.canDeliver(order));
    }
    @Test
    void testExceedMaxDistance() {
        BicycleDriver driver = new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0);
        Order order = new Order(1, null, null, null,
                0.0, 7.0, "Nablus");
        assertFalse(driver.canDeliver(order));
    }
    @Test
    void testZeroDeliveryDistance() {
        BicycleDriver driver = new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0);
        Order order = new Order(1, null, null, null,
                0.0, 0.0, "Nablus");
        assertFalse(driver.canDeliver(order));
    }
    @Test
    void testNullOrder() {
        BicycleDriver driver = new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0);
        assertFalse(driver.canDeliver(null));
    }
    @Test
    void testNoArgConstructor() {
        BicycleDriver driver = new BicycleDriver();
        assertNotNull(driver);
    }
    }
