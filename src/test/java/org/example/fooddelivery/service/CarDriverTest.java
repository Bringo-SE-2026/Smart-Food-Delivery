package org.example.fooddelivery.service;
import static org.junit.jupiter.api.Assertions.*;
import org.example.fooddelivery.domain.CarDriver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.OrderItem;
import org.junit.jupiter.api.BeforeEach;
import java.util.List;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

public class CarDriverTest {
    private MenuItem menuItem;
    @BeforeEach
    void setUp() {
        menuItem = new MenuItem(1, "Burger", 20.0, true);
    }
@Test
    void testValidConstructor() {
    CarDriver driver =new CarDriver(5,"Qais",4.0,10.0,20);
    assertEquals(20, driver.getMaxOrderItems());
}
    @Test
    void testZeroMaxOrderItems() {
    assertThrows(IllegalArgumentException.class,()->
    new CarDriver(5,"Qais",4.0,10.0,0));
    }
    @Test
    void testNegativeMaxOrderItems() {
        assertThrows(IllegalArgumentException.class,()->
                new CarDriver(5,"Qais",4.0,10.0,-5));
    }
    @Test
    void testNullOrder() {
        CarDriver driver =new CarDriver(5,"Qais",4.0,10.0,20);
        assertFalse(driver.canDeliver(null));
    }
    @Test
    void testZeroDeliveryDistance() {
        CarDriver driver =new CarDriver(5,"Qais",4.0,10.0,20);
        Order order = new Order(1, null, null, null,
                0.0, 0.0, "Nablus");
        assertFalse(driver.canDeliver(order));

    }

    @Test
    void testNoArgConstructor() {
        CarDriver driver = new CarDriver();
        assertNotNull(driver);
    }
    @Test
    void testCanDeliverWithinMaxOrderItems()
    {
        CarDriver carDriver=new CarDriver(5,"Qais",4.0,10.0,20);
        OrderItem orderItem=new OrderItem(menuItem,5);
        List<OrderItem> items =new ArrayList<>();
        items.add(orderItem);
        Order order = new Order(1, null, null, items,
                0.0, 3.0, "Nablus");

        assertTrue(carDriver.canDeliver(order));
    }
    @Test
    void testCanDeliverAtMaxOrderItems()
    {
        CarDriver carDriver=new CarDriver(5,"Qais",4.0,10.0,20);
        OrderItem orderItem=new OrderItem(menuItem,20);
        List<OrderItem> items =new ArrayList<>();
        items.add(orderItem);
        Order order = new Order(1, null, null, items,
                0.0, 3.0, "Nablus");

        assertTrue(carDriver.canDeliver(order));
    }
    @Test
    void testExceedMaxOrderItems()
    {
        CarDriver carDriver=new CarDriver(5,"Qais",4.0,10.0,20);
        OrderItem orderItem=new OrderItem(menuItem,30);
        List<OrderItem> items =new ArrayList<>();
        items.add(orderItem);
        Order order = new Order(1, null, null, items,
                0.0, 3.0, "Nablus");

        assertFalse(carDriver.canDeliver(order));
    }
    @Test
    void testZeroTotalItemQuantity()
    {
        CarDriver carDriver=new CarDriver(5,"Qais",4.0,10.0,20);
        OrderItem orderItem=new OrderItem(menuItem,0);
        List<OrderItem> items =new ArrayList<>();
        items.add(orderItem);
        Order order = new Order(1, null, null, items,
                0.0, 3.0, "Nablus");

        assertFalse(carDriver.canDeliver(order));
    }
    @Test
    void testNegativeTotalItemQuantity()
    {
        CarDriver carDriver=new CarDriver(5,"Qais",4.0,10.0,20);
        OrderItem orderItem=new OrderItem(menuItem,-5);
        List<OrderItem> items =new ArrayList<>();
        items.add(orderItem);
        Order order = new Order(1, null, null, items,
                0.0, 3.0, "Nablus");

        assertFalse(carDriver.canDeliver(order));
    }
    @Test
    void testMultipleOrderItems() {
        CarDriver carDriver = new CarDriver(5, "Qais", 4.0, 10.0, 20);

        MenuItem pizza = new MenuItem(2, "Pizza", 30.0, true);
        MenuItem fries = new MenuItem(3, "Fries", 10.0, true);

        List<OrderItem> items = new ArrayList<>();
        items.add(new OrderItem(menuItem, 5));
        items.add(new OrderItem(pizza, 7));
        items.add(new OrderItem(fries, 4));

        Order order = new Order(1, null, null, items, 0.0, 3.0, "Nablus");

        assertEquals(16, order.getTotalItemQuantity());
        assertTrue(carDriver.canDeliver(order));
    }
}

