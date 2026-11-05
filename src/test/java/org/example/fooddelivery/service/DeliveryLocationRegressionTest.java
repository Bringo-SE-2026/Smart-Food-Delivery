package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryLocationRegressionTest {

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    @Test
    void testDeliveryDistanceUsesRestaurantCoordinates() throws Exception {
        User userWithCoords = new User("Customer1", "pass", Role.Customer, "Cust", "059", 30.0500, 31.2400);
        Restaurant nearRest = new Restaurant(1, "Near", true, "Fast Food", 30.0444, 31.2357);
        Restaurant farRest = new Restaurant(2, "Far", true, "Fast Food", 30.0900, 31.3200);

        double nearDist = CustomerServices.calculateDeliveryDistance(userWithCoords, nearRest);
        double farDist = CustomerServices.calculateDeliveryDistance(userWithCoords, farRest);
        assertTrue(farDist > nearDist, "Distance to farther restaurant coordinates should be greater");
    }

    @Test
    void testRecognizedAddressCanResolveWithoutCustomerCoordinates() throws Exception {
        Restaurant nearRest = new Restaurant(1, "Near", true, "Fast Food", 30.0444, 31.2357);

        double addressDist = CustomerServices.calculateDeliveryDistance(null, nearRest, "Maadi, Cairo");
        assertTrue(addressDist > 1.0 && addressDist <= 15.0);
    }

    @Test
    void testRecognizedReplacementAddressOverridesOldCoordinates() {
        RestaurantRepository restRepo = new RestaurantRepository(false);
        Restaurant nablusRest = restRepo.findById(1);
        MenuItem burger = nablusRest.getMenu().get(0);
        ShoppingCart.Snapshot nablusSnap = new ShoppingCart.Snapshot(nablusRest, List.of(new OrderItem(burger, 1)));
        CustomerServices nablusServices = new CustomerServices(
                restRepo, OrderRepository.createIsolated(), UserRepository.createIsolated(), new DriverRepository(false));
        User customer = new User("Nbogh", "124124.g", Role.Customer, "Nbogh", "0599000001", 32.2211, 35.2544);
        customer.setAddress("Nablus");

        double[] cairoCoords = CustomerServices.resolveDestinationCoordinates(customer, "Cairo");
        assertNotNull(cairoCoords);
        assertEquals(30.0444, cairoCoords[0], 0.01);
        assertEquals(31.2357, cairoCoords[1], 0.01);
    }
}