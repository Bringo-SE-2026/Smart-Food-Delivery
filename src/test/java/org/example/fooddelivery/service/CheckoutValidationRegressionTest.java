package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.service.strategy.PeakHourPricingStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckoutValidationRegressionTest {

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
    void testCheckoutRejectsRestaurantClosedAfterSnapshot() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();

        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        Restaurant initialRest = restRepo.findById(1);
        MenuItem burger = initialRest.getMenu().stream()
                .filter(m -> m.getId() == 1)
                .findFirst()
                .orElseThrow();

        ShoppingCart cart = new ShoppingCart();
        cart.add(initialRest, burger, 1);
        ShoppingCart.Snapshot snapshot = cart.snapshot();

        Restaurant closedRest = new Restaurant(1, "Burger King", false, "Fast Food", 30.0444, 31.2357);
        closedRest.addMenuItem(new MenuItem(1, "Burger", 20.0, true));
        restRepo.saveRestaurant(closedRest);
        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, snapshot, "Nablus"));
    }

    @Test
    void testCheckoutRejectsMenuPriceChangedAfterSnapshot() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();

        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        Restaurant initialRest = restRepo.findById(1);
        MenuItem burger = initialRest.getMenu().stream()
                .filter(m -> m.getId() == 1)
                .findFirst()
                .orElseThrow();

        ShoppingCart cart = new ShoppingCart();
        cart.add(initialRest, burger, 1);
        ShoppingCart.Snapshot snapshot = cart.snapshot();

        Restaurant repricedRest = new Restaurant(1, "Burger King", true, "Fast Food", 30.0444, 31.2357);
        repricedRest.addMenuItem(new MenuItem(1, "Burger", 25.0, true));
        restRepo.saveRestaurant(repricedRest);
        restRepo.saveMenuItem(1, repricedRest.getMenu().get(0));
        assertThrows(IllegalStateException.class,
                () -> services.checkout(customer, snapshot, "Nablus"));
    }

    @Test
    void testCheckoutRejectsItemMadeUnavailableAfterSnapshot() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();

        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        Restaurant initialRest = restRepo.findById(1);
        MenuItem burger = initialRest.getMenu().stream()
                .filter(m -> m.getId() == 1)
                .findFirst()
                .orElseThrow();

        ShoppingCart cart = new ShoppingCart();
        cart.add(initialRest, burger, 1);
        ShoppingCart.Snapshot snapshot = cart.snapshot();

        Restaurant unavailRest = new Restaurant(1, "Burger King", true, "Fast Food", 30.0444, 31.2357);
        unavailRest.addMenuItem(new MenuItem(1, "Burger", 20.0, false));
        restRepo.saveRestaurant(unavailRest);
        restRepo.saveMenuItem(1, unavailRest.getMenu().get(0));
        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, snapshot, "Nablus"));
    }

    @Test
    void testCheckoutRejectsItemRemovedAfterSnapshot() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();

        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        Restaurant initialRest = restRepo.findById(1);
        MenuItem burger = initialRest.getMenu().stream()
                .filter(m -> m.getId() == 1)
                .findFirst()
                .orElseThrow();

        ShoppingCart cart = new ShoppingCart();
        cart.add(initialRest, burger, 1);
        ShoppingCart.Snapshot snapshot = cart.snapshot();

        Restaurant emptyMenuRest = new Restaurant(1, "Burger King", true, "Fast Food", 30.0444, 31.2357);
        restRepo.saveRestaurant(emptyMenuRest);
        restRepo.findById(1).getMenu().clear();
        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, snapshot, "Nablus"));
    }

    @Test
    void testCheckoutRejectsInvalidSnapshotQuantity() {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();

        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        Restaurant initialRest = restRepo.findById(1);
        MenuItem burger = initialRest.getMenu().stream()
                .filter(m -> m.getId() == 1)
                .findFirst()
                .orElseThrow();

        ShoppingCart cart = new ShoppingCart();
        cart.add(initialRest, burger, 1);
        ShoppingCart.Snapshot snapshot = cart.snapshot();
        Restaurant emptyMenuRest = new Restaurant(1, "Burger King", true, "Fast Food", 30.0444, 31.2357);
        restRepo.saveRestaurant(emptyMenuRest);
        restRepo.findById(1).getMenu().clear();
        Restaurant validRest = new Restaurant(1, "Burger King", true, "Fast Food", 30.0444, 31.2357);
        validRest.addMenuItem(new MenuItem(1, "Burger", 20.0, true));
        restRepo.saveRestaurant(validRest);
        restRepo.createMenuItem(1, validRest.getMenu().get(0));

        ShoppingCart.Snapshot badQtySnapshot = new ShoppingCart.Snapshot(
                validRest,
                List.of(new OrderItem(new MenuItem(1, "Burger", 20.0, true), 0)));
        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, badQtySnapshot, "Nablus"));
    }

    @Test
    void testOrderRejectsMeaninglessDeliveryAddresses() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> validItems = List.of(new OrderItem(burger, 1));

        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(customer, restaurant, validItems, 3.0, "???"));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(customer, restaurant, validItems, 3.0, "12345"));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(customer, restaurant, validItems, 3.0, "a"));
    }

    @Test
    void testOrderRejectsZeroMenuPrice() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> validItems = List.of(new OrderItem(burger, 1));

        MenuItem zeroPriceItem = new MenuItem(2, "Freebie", 0.0, true);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(customer, restaurant, List.of(new OrderItem(zeroPriceItem, 1)), 3.0, "Nablus"));
    }

    @Test
    void testOrderRejectsNaNMenuPrice() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> validItems = List.of(new OrderItem(burger, 1));

        MenuItem nanPriceItem = new MenuItem(3, "NaNItem", Double.NaN, true);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(customer, restaurant, List.of(new OrderItem(nanPriceItem, 1)), 3.0, "Nablus"));
    }

    @Test
    void testOrderRejectsPriceMultiplicationOverflow() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> validItems = List.of(new OrderItem(burger, 1));

        MenuItem hugePriceItem = new MenuItem(4, "Huge", Double.MAX_VALUE, true);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(customer, restaurant, List.of(new OrderItem(hugePriceItem, 2)), 3.0, "Nablus"));
    }

    @Test
    void testCartRejectsOverflowingMoneyAmount() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> validItems = List.of(new OrderItem(burger, 1));

        ShoppingCart cart = new ShoppingCart();
        assertThrows(IllegalArgumentException.class,
                () -> cart.add(restaurant, burger, Integer.MAX_VALUE));
    }

    @Test
    void testOrderItemQuantityAdditionRejectsOverflow() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> validItems = List.of(new OrderItem(burger, 1));

        Order overflowQtyOrder = new Order(
                10,
                customer,
                restaurant,
                List.of(new OrderItem(burger, Integer.MAX_VALUE), new OrderItem(burger, 1)),
                40.0,
                3.0,
                "Nablus");
        assertThrows(ArithmeticException.class, overflowQtyOrder::getTotalItemQuantity);
    }

    @Test
    void auditFinding1_emptyMenuDoesNotBypassValidationAndCheckoutValidatesLiveMenu() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        Restaurant emptyMenuRestaurant = new Restaurant(10, "Empty Menu Rest", true);
        MenuItem phantomItem = new MenuItem(99, "Phantom Burger", 20.0, true);
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createOrder(customer, emptyMenuRestaurant, List.of(new OrderItem(phantomItem, 1)), 3.0, "Nablus"));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createExpressOrder(customer, emptyMenuRestaurant, List.of(new OrderItem(phantomItem, 1)), 3.0, "Nablus"));
        assertThrows(IllegalArgumentException.class,
                () -> orderService.createScheduledOrder(customer, emptyMenuRestaurant, List.of(new OrderItem(phantomItem, 1)), 3.0, "Nablus", LocalDateTime.now().plusHours(2)));
    }

    @Test
    void testRepricingRequiresTheRecordedDeliveryDistance() {
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant r = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 20.0, true);
        r.addMenuItem(burger);
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        Order repricingOrder = orderService.createOrder(customer, r, List.of(new OrderItem(burger, 2)), 4.5, "Nablus");

        assertThrows(IllegalArgumentException.class,
                () -> orderService.calculateOrderTotal(repricingOrder.getOrderID(), 2.0, new NormalPricingStrategy()));
        double repriced = orderService.calculateOrderTotal(repricingOrder.getOrderID(), 4.5, new PeakHourPricingStrategy());
        assertEquals(repricingOrder.getFinalPrice(), repriced, 0.001);
    }

    @Test
    void testFailedCheckoutPreservesCustomerProfile() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo, driverRepo);

        User customer = userRepo.findByUsername("Nbogh");

        assertEquals("Nablus", customer.getAddress());
        Restaurant closedRest = new Restaurant(2, "Pizza Time", false, "Pizza", 32.2250, 35.2420);
        MenuItem margarita = new MenuItem(3, "Margarita", 30.0, true);
        closedRest.addMenuItem(margarita);
        ShoppingCart.Snapshot failingSnapshot = new ShoppingCart.Snapshot(closedRest, List.of(new OrderItem(margarita, 1)));
        assertThrows(IllegalArgumentException.class,
                () -> services.checkout(customer, failingSnapshot, "Rafidia, Nablus"));
        assertEquals("Nablus", customer.getAddress(), "Failed checkout must not mutate customer address");
    }
}