package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.service.strategy.DriverSelectionStrategy;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

public class DeliveryServiceTest {
    @BeforeEach
    void resetDrivers() {
        DriverRepository repo = new DriverRepository();
        for (Driver d : repo.getAllDrivers()) {
            d.setAvailable(true);
        }
    }

    @Test
    void testOrderAlreadyHasDriver()
    {
        DriverRepository driverRepository=new DriverRepository();
        DriverSelectionStrategy driverSelectionStrategy=new NearestDriverStrategy();
        DeliveryService deliveryService=new DeliveryService(driverRepository,driverSelectionStrategy);

        MenuItem menuItem=new MenuItem(1, "Burger", 20.0, true);
        List<OrderItem> orderItemList=new ArrayList<>();
        orderItemList.add(new OrderItem(menuItem,3));
        User customer=new User("Ahmad","123123", Role.Customer);
        Restaurant restaurant=new Restaurant(1, "Burger King", true);
        restaurant.addMenuItem(menuItem);
        Order order=new Order(1,customer,restaurant,orderItemList,
                60.0,5.0,"Nablus");

        Driver driver1=new Driver(1,"Adam",4.0,10);
        order.setDriver(driver1);
        assertThrows(IllegalStateException.class, () -> {deliveryService.assignDriver(order);});
    }
    @Test
    void testObserverNotifiedWhenDriverIsAssigned() {
        DriverRepository driverRepository = new DriverRepository();
        DriverSelectionStrategy strategy = new NearestDriverStrategy();
        DeliveryService deliveryService = new DeliveryService(driverRepository, strategy);

        org.example.fooddelivery.service.observer.OrderObserver mockObserver =
                org.mockito.Mockito.mock(org.example.fooddelivery.service.observer.OrderObserver.class);
        deliveryService.addObserver(mockObserver);

        MenuItem menuItem = new MenuItem(1, "Burger", 20.0, true);
        List<OrderItem> items = new ArrayList<>();
        items.add(new OrderItem(menuItem, 2));
        Order order = new Order(1, null, null, items, 40.0, 4.0, "Nablus");

        deliveryService.assignDriver(order);

        org.mockito.Mockito.verify(mockObserver, org.mockito.Mockito.times(1)).update(order);
    }

    @Test
    void testNoAvailableDrivers()
    {
        DriverRepository driverRepository=new DriverRepository();
        DriverSelectionStrategy driverSelectionStrategy=new NearestDriverStrategy();
        DeliveryService deliveryService=new DeliveryService(driverRepository,driverSelectionStrategy);

        for (Driver driver : driverRepository.getAllDrivers()) {
            driver.setAvailable(false);
        }

        MenuItem menuItem=new MenuItem(1, "Burger", 20.0, true);
        List<OrderItem> orderItemList=new ArrayList<>();
        orderItemList.add(new OrderItem(menuItem,3));
        User customer=new User("Ahmad","123123", Role.Customer);
        Restaurant restaurant=new Restaurant(1, "Burger King", true);
        restaurant.addMenuItem(menuItem);
        Order order=new Order(1,customer,restaurant,orderItemList,
                60.0,5.0,"Nablus");

        assertThrows(IllegalStateException.class, () -> {deliveryService.assignDriver(order);});
    }
    @Test
    void testAssignDriverSuccessfully()
    {
        DriverRepository driverRepository=new DriverRepository();
        DriverSelectionStrategy driverSelectionStrategy=new NearestDriverStrategy();
        DeliveryService deliveryService=new DeliveryService(driverRepository,driverSelectionStrategy);
        List <Driver> driverList=driverRepository.getAllDrivers();
        driverList.get(0).setAvailable(false);
        driverList.get(1).setAvailable(true);

        MenuItem menuItem=new MenuItem(1, "Burger", 20.0, true);
        List<OrderItem> orderItemList=new ArrayList<>();
        orderItemList.add(new OrderItem(menuItem,3));
        User customer=new User("Ahmad","123123", Role.Customer);
        Restaurant restaurant=new Restaurant(1, "Burger King", true);
        restaurant.addMenuItem(menuItem);
        Order order=new Order(1,customer,restaurant,orderItemList,
                60.0,5.0,"Nablus");
        deliveryService.assignDriver(order);
        assertSame(driverList.get(1), order.getDriver());
        assertFalse(driverList.get(1).isAvailable());
    }
    @Test
    void testAssignDriverSkipsIneligibleNearestDriver() {
        DriverRepository driverRepository = new DriverRepository();
        DriverSelectionStrategy strategy = new NearestDriverStrategy();
        DeliveryService deliveryService = new DeliveryService(driverRepository, strategy);

        List<Driver> drivers = driverRepository.getAllDrivers();

        MenuItem menuItem = new MenuItem(1, "Burger", 20.0, true);
        List<OrderItem> items = new ArrayList<>();
        items.add(new OrderItem(menuItem, 3));

        Order order = new Order(1, null, null, items,
                60.0, 10.0, "Nablus");

        deliveryService.assignDriver(order);

        assertSame(drivers.get(1), order.getDriver());
    }

    @Test
    void testCannotAssignDriverToDeliveredOrCancelledOrder() {
        DriverRepository driverRepository = new DriverRepository();
        DeliveryService deliveryService = new DeliveryService(driverRepository, new NearestDriverStrategy());
        MenuItem menuItem = new MenuItem(1, "Burger", 20.0, true);
        List<OrderItem> items = new ArrayList<>();
        items.add(new OrderItem(menuItem, 2));
        Order order = Order.restoreFromDatabase(1, null, null, items, 40.0, 4.0, "Nablus",
                null, 40.0, false, OrderStatus.DELIVERED);
        assertThrows(IllegalStateException.class, () -> deliveryService.assignDriver(order));
    }
}
