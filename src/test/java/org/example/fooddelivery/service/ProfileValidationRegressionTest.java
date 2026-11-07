package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProfileValidationRegressionTest {

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @Test
    void testInvalidProfileAddressIsRejected() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo, driverRepo);

        User customer = userRepo.findByUsername("Nbogh");

        User invalidAddrUser = new User("Nbogh", "124124.g", Role.Customer, "Nbogh", "0599000001", 32.2211, 35.2544);
        invalidAddrUser.setAddress("???");
        assertThrows(IllegalArgumentException.class, () -> userRepo.updateUser(invalidAddrUser));
    }
}