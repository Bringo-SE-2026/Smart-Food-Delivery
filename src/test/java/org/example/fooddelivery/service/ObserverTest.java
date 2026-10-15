package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.example.fooddelivery.service.observer.DriverNotifier;
import org.example.fooddelivery.service.observer.RestaurantNotifier;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

public class ObserverTest {
    @Test
    void testNotifiersExecution() {
        User customer = new User("Reem", "pass", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Orgada", true);
        Driver driver = new Driver(1, "Adam", 3.0, 10.0);

        Order order = new Order(101, customer, restaurant, Collections.emptyList(), 50.0, 3.0, "Nablus");
        order.setDriver(driver);

        RestaurantNotifier restaurantNotifier = new RestaurantNotifier();
        assertDoesNotThrow(() -> restaurantNotifier.update(order));
        assertDoesNotThrow(() -> restaurantNotifier.update(null));

        DriverNotifier driverNotifier = new DriverNotifier();
        assertDoesNotThrow(() -> driverNotifier.update(order));
        assertDoesNotThrow(() -> driverNotifier.update(null));

        CustomerNotifier customerNotifier = new CustomerNotifier();
        assertDoesNotThrow(() -> customerNotifier.update(order));
        assertDoesNotThrow(() -> customerNotifier.update(null));
    }
}
