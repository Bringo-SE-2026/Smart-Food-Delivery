package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CartReplacementRegressionTest {

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    @Test
    void testCrossRestaurantCartRequiresExplicitReplacement() throws Exception {
        RestaurantRepository restRepo = new RestaurantRepository(false);
        OrderRepository orderRepo = OrderRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        DriverRepository driverRepo = new DriverRepository(false);
        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo, driverRepo);

        User customer = userRepo.findByUsername("Nbogh");
        MenuItem margarita = new MenuItem(3, "Margarita", 30.0, true);

        Restaurant r1 = restRepo.findById(1);
        MenuItem burger = r1.getMenu().get(0);
        Restaurant r2Open = new Restaurant(2, "Pizza Time", true, "Pizza", 32.2250, 35.2420);
        r2Open.addMenuItem(margarita);
        org.example.fooddelivery.presentation.CustomerSession.clearForUser(customer);
        org.example.fooddelivery.presentation.CustomerSession.addItemForUser(customer, r1, burger, 1);
        assertThrows(IllegalStateException.class,
                () -> org.example.fooddelivery.presentation.CustomerSession.addItemForUser(customer, r2Open, margarita, 1));
        assertEquals(1, org.example.fooddelivery.presentation.CustomerSession.forUser(customer).cart().restaurant().getId());
        org.example.fooddelivery.presentation.CustomerSession.addItemForUser(customer, r2Open, margarita, 1, true);
        assertEquals(2, org.example.fooddelivery.presentation.CustomerSession.forUser(customer).cart().restaurant().getId());
        org.example.fooddelivery.presentation.CustomerSession.clearForUser(customer);
    }
}