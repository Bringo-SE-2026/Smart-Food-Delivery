package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class RepositoryTest {
    @Test
    void testUserRepository() {
        UserRepository repo = new UserRepository();
        assertNotNull(repo.findByUsername("Nbogh"));
        assertNull(repo.findByUsername("non_existing_user"));
    }

    @Test
    void testRestaurantRepository() {
        RestaurantRepository repo = new RestaurantRepository();
        List<Restaurant> list = repo.getAllRestaurants();
        assertNotNull(list);
        assertFalse(list.isEmpty());
    }
    @Test
    void testExtendedRepositoryOperations() {
        UserRepository userRepo = new UserRepository();
        User newUser = new User("test_user_cov", "pass123", Role.Customer, "Test Name", "0599000000", 32.22, 35.25);
        newUser.setAddress("Nablus");
        userRepo.addUser(newUser);
        assertNotNull(userRepo.findByUsername("test_user_cov"));
        assertFalse(userRepo.getAllUsers().isEmpty());

        RestaurantRepository restRepo = new RestaurantRepository();
        assertDoesNotThrow(restRepo::syncFromDatabase);

        OrderRepository orderRepo = new OrderRepository();
        assertFalse(orderRepo.getAllOrders().isEmpty());
        assertNotNull(orderRepo.findOrdersByCustomer("Ahmad"));
    }

    @Test
    void testDriverRepository() {
        DriverRepository repo = new DriverRepository();
        List<Driver> drivers = repo.getAllDrivers();
        assertNotNull(drivers);
        assertFalse(drivers.isEmpty());
    }

    @Test
    void testOrderRepository() {
        OrderRepository repo = new OrderRepository();
        Order existing = repo.findById(1);
        assertNotNull(existing);

        User customer = new User("mohammad", "126126", Role.Customer);
        Restaurant restaurant = new Restaurant(10, "mohammad", true);
        Order newOrder = new Order(999, customer, restaurant, Collections.emptyList(), 50.0, 3.0, "Nablus");

        repo.saveOrder(newOrder);
        assertEquals(newOrder, repo.findById(999));

    }
}
