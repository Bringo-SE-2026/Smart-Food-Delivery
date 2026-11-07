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

    @Test
    void testRestaurantCoordinatesRetainValuesAndRejectInvalidChanges() throws Exception {
        Restaurant r = new Restaurant(
                1, "Cairo Kitchen", true, "Fast Food", 30.0444, 31.2357);

        assertEquals(30.0444, r.getLatitude());
        assertEquals(31.2357, r.getLongitude());
        assertThrows(IllegalArgumentException.class, () -> r.setLatitude(95.0));
        assertThrows(IllegalArgumentException.class, () -> r.setLongitude(-190.0));
    }

    @Test
    void testSavedMapCoordinatesAreNotReplacedByAddressCityCenter() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        Restaurant nablusRest = restRepo.findById(1);
        MenuItem burger = nablusRest.getMenu().get(0);
        ShoppingCart.Snapshot nablusSnap = new ShoppingCart.Snapshot(
                nablusRest, List.of(new OrderItem(burger, 1)));

        CustomerServices nablusServices = new CustomerServices(
                restRepo,
                OrderRepository.createIsolated(),
                UserRepository.createIsolated(),
                DriverRepository.createIsolated());

        User farCustomerWithNablusText = new User(
                "FarCustomer", "pass", Role.Customer,
                "Far Cust", "059", 32.5500, 35.2544);
        farCustomerWithNablusText.setAddress("Outskirts Rd, Nablus Governorate");

        double[] resolvedFar = CustomerServices.resolveDestinationCoordinates(
                farCustomerWithNablusText, "Outskirts Rd, Nablus Governorate");

        assertNotNull(resolvedFar);
        assertEquals(32.5500, resolvedFar[0], 0.0001);
        assertEquals(35.2544, resolvedFar[1], 0.0001);

        double farDistKm = CustomerServices.calculateDeliveryDistance(
                farCustomerWithNablusText,
                nablusRest,
                "Outskirts Rd, Nablus Governorate");

        assertTrue(farDistKm > 30.0,
                "Saved map coordinates > 30 km away must not collapse to 0.68 km city center");

        assertThrows(IllegalArgumentException.class,
                () -> nablusServices.checkout(
                        farCustomerWithNablusText,
                        nablusSnap,
                        "Outskirts Rd, Nablus Governorate"));
    }

    @Test
    void testUnknownReplacementAddressNeverFallsBackToInventedDistance() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        Restaurant nablusRest = restRepo.findById(1);
        MenuItem burger = nablusRest.getMenu().get(0);

        ShoppingCart.Snapshot nablusSnap = new ShoppingCart.Snapshot(
                nablusRest, List.of(new OrderItem(burger, 1)));

        CustomerServices nablusServices = new CustomerServices(
                restRepo,
                OrderRepository.createIsolated(),
                UserRepository.createIsolated(),
                DriverRepository.createIsolated());

        User customer = new User(
                "Nbogh", "124124.g", Role.Customer,
                "Nbogh", "0599000001", 32.2211, 35.2544);
        customer.setAddress("Nablus");

        assertNull(CustomerServices.resolveDestinationCoordinates(
                customer, "Unknown Custom Street 42"));

        assertThrows(IllegalArgumentException.class,
                () -> CustomerServices.calculateDeliveryDistance(
                        customer, nablusRest, "Unknown Custom Street 42"));

        assertThrows(IllegalArgumentException.class,
                () -> nablusServices.checkout(
                        customer, nablusSnap, "Unknown Custom Street 42"));
    }

    @Test
    void testMissingRestaurantCoordinatesRejectDistanceAndCheckout() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        Restaurant nablusRest = restRepo.findById(1);
        MenuItem burger = nablusRest.getMenu().get(0);

        ShoppingCart.Snapshot nablusSnap = new ShoppingCart.Snapshot(
                nablusRest, List.of(new OrderItem(burger, 1)));

        CustomerServices nablusServices = new CustomerServices(
                restRepo,
                OrderRepository.createIsolated(),
                UserRepository.createIsolated(),
                DriverRepository.createIsolated());

        User customer = new User(
                "Nbogh", "124124.g", Role.Customer,
                "Nbogh", "0599000001", 32.2211, 35.2544);
        customer.setAddress("Nablus");

        Restaurant missingCoordsRest = new Restaurant(99, "No Coords Kitchen", true);
        MenuItem missingCoordsBurger = new MenuItem(
                99, burger.getName(), burger.getPrice(), true);
        missingCoordsRest.addMenuItem(missingCoordsBurger);
        restRepo.createRestaurant(missingCoordsRest);

        ShoppingCart.Snapshot missingCoordsSnap = new ShoppingCart.Snapshot(
                missingCoordsRest, List.of(new OrderItem(missingCoordsBurger, 1)));

        assertThrows(IllegalArgumentException.class,
                () -> CustomerServices.calculateDeliveryDistance(
                        customer, missingCoordsRest, "Nablus"));

        assertThrows(IllegalArgumentException.class,
                () -> nablusServices.checkout(
                        customer, missingCoordsSnap, "Nablus"));
    }

    @Test
    void testCheckoutRejectsUnroundedDistanceJustBeyond15Km() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        Restaurant nablusRest = restRepo.findById(1);
        MenuItem burger = nablusRest.getMenu().get(0);

        ShoppingCart.Snapshot nablusSnap = new ShoppingCart.Snapshot(
                nablusRest, List.of(new OrderItem(burger, 1)));

        CustomerServices nablusServices = new CustomerServices(
                restRepo,
                OrderRepository.createIsolated(),
                UserRepository.createIsolated(),
                DriverRepository.createIsolated());

        User customer = new User(
                "Nbogh", "124124.g", Role.Customer,
                "Nbogh", "0599000001", 32.2211, 35.2544);
        customer.setAddress("Nablus");

        Restaurant boundaryRest = new Restaurant(
                88, "Boundary Kitchen", true, "Fast Food",
                32.091565, 35.232000);

        MenuItem boundaryBurger = new MenuItem(
                88, burger.getName(), burger.getPrice(), true);
        boundaryRest.addMenuItem(boundaryBurger);
        restRepo.createRestaurant(boundaryRest);

        double boundaryDist = CustomerServices.calculateDeliveryDistance(
                customer, boundaryRest, "Rafidia, Nablus");

        assertTrue(boundaryDist > 15.0 && boundaryDist < 15.005,
                "Expected unrounded distance between 15.000 and 15.005 km, got: "
                        + boundaryDist);

        ShoppingCart.Snapshot boundarySnap = new ShoppingCart.Snapshot(
                boundaryRest, List.of(new OrderItem(boundaryBurger, 1)));

        assertThrows(IllegalArgumentException.class,
                () -> nablusServices.checkout(
                        customer, boundarySnap, "Rafidia, Nablus"));
    }
}