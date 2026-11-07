package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AccountRegistrationRegressionTest {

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
    void testConcurrentNormalizedRegistrationHasOneWinner() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo, driverRepo);

        User customer = userRepo.findByUsername("Nbogh");

        java.util.concurrent.CountDownLatch regLatch = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger regSuccesses = new java.util.concurrent.atomic.AtomicInteger(0);
        Runnable regTask1 = () -> {
            try {
                regLatch.await();
                userRepo.addUser(new User("ConcurrentUser", "pass1", Role.Customer));
                regSuccesses.incrementAndGet();
            } catch (Exception ignored) {
            }
        };
        Runnable regTask2 = () -> {
            try {
                regLatch.await();
                userRepo.addUser(new User("concurrentuser", "pass2", Role.Customer));
                regSuccesses.incrementAndGet();
            } catch (Exception ignored) {
            }
        };
        Thread rt1 = new Thread(regTask1);
        Thread rt2 = new Thread(regTask2);
        rt1.start();
        rt2.start();
        regLatch.countDown();
        rt1.join();
        rt2.join();
        assertEquals(1, regSuccesses.get(), "Case-insensitive concurrent signups must allow only one registration");
    }

    @Test
    void testLoginPreservesExactPasswordWhitespace() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo, driverRepo);

        User customer = userRepo.findByUsername("Nbogh");

        AuthService authService = new AuthService(userRepo);
        assertThrows(IllegalArgumentException.class, () -> authService.login("Nbogh", "  124124.g  "),
                "Password with extra leading/trailing whitespace must be rejected");
        assertNotNull(authService.login("Nbogh", "124124.g"));
    }
}