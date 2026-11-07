package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.service.strategy.FastestDriverStrategy;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.service.strategy.PeakHourPricingStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;

import java.time.LocalDateTime;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.*;

class CustomerAndManagerServicesTest {

    private RestaurantRepository restRepo;
    private OrderRepository orderRepo;
    private DriverRepository driverRepo;
    private UserRepository userRepo;
    private Restaurant rest;
    private MenuItem burger;
    private Driver eligibleDriver;
    private ShoppingCart cart;
    private CustomerServices customerServices;
    private ManagerServices managerServices;
    private User cust;
    private User mgr;

    @BeforeEach
    void setUp() {
        org.example.fooddelivery.persistence.DatabaseConnection.resetConnectionState();
        org.example.fooddelivery.persistence.DatabaseConnection.setDatabaseUrlForTesting("");
        org.example.fooddelivery.persistence.DatabaseConnection.clearTemporaryStorage();

        restRepo = new RestaurantRepository();
        orderRepo = new OrderRepository();
        driverRepo = new DriverRepository();
        userRepo = new UserRepository();

        rest = new Restaurant(1, "Burger King", true, "Fast Food", 32.2211, 35.2544);
        burger = new MenuItem(1, "Burger", 20.0, true);
        rest.addMenuItem(burger);
        restRepo.saveRestaurant(rest);
        restRepo.saveMenuItem(1, burger);

        eligibleDriver = new BicycleDriver(1, "Adam", 3.0, 8.0, 10.0);
        eligibleDriver.setAvailable(true);
        driverRepo.saveDriver(eligibleDriver);

        cart = new ShoppingCart();
        customerServices = new CustomerServices(restRepo, orderRepo, userRepo);
        User foundCust = userRepo.findByUsername("Nbogh");
        if (foundCust == null) {
            foundCust = new User("Nbogh", "124124.g", Role.Customer);
            userRepo.addUser(foundCust);
        }
        cust = foundCust;
        cust.setRole(Role.Customer);
        cust.setLatitude(32.2250);
        cust.setLongitude(35.2600);
        managerServices = new ManagerServices(restRepo, orderRepo, driverRepo, userRepo);
        mgr = new User("Raneem", "1234r", Role.Manger);
    }

    @AfterEach
    void tearDown() {
        org.example.fooddelivery.persistence.DatabaseConnection.resetConnectionState();
        org.example.fooddelivery.persistence.DatabaseConnection.clearTemporaryStorage();
    }

    private void addThreeBurgersToCart() {
        cart.add(rest, burger, 2);
        cart.setQuantity(1, 3);
    }

    @Test
    void testMoneyRoundsToTwoDecimalPlaces() {
        assertEquals(12.35, ShoppingCart.roundMoney(12.346), 0.001);
    }

    @Test
    void testMoneyRejectsNaN() {
        assertThrows(IllegalArgumentException.class, () -> ShoppingCart.roundMoney(Double.NaN));
    }

    @Test
    void testEmptyCartCannotProduceCheckoutSnapshot() {
        assertTrue(cart.isEmpty());
        assertThrows(IllegalStateException.class, cart::snapshot);
    }

    @Test
    void testCartAdditionTracksQuantitySubtotalAndRestaurant() {
        cart.add(rest, burger, 2);

        assertEquals(2, cart.totalQuantity());
        assertEquals(40.0, cart.subtotal(), 0.001);
        assertEquals(1, cart.lines().size());
        assertEquals(rest, cart.restaurant());
    }

    @Test
    void testCartLineTotalUsesItsQuantity() {
        assertEquals(60.0, new ShoppingCart.Line(1, "Burger", 20.0, 3).total(), 0.001);
    }

    @Test
    void testCartQuantityCanBeChanged() {
        cart.add(rest, burger, 2);

        cart.setQuantity(1, 3);
        assertEquals(3, cart.totalQuantity());
    }

    @Test
    void testCartQuantityMustRemainPositive() {
        addThreeBurgersToCart();

        assertThrows(IllegalArgumentException.class, () -> cart.setQuantity(1, 0));
    }

    @Test
    void testCartRejectsAnotherRestaurant() {
        addThreeBurgersToCart();
        Restaurant otherRest = new Restaurant(2, "Pizza Time", true);
        MenuItem pizza = new MenuItem(3, "Margarita", 30.0, true);
        otherRest.addMenuItem(pizza);

        assertThrows(IllegalStateException.class, () -> cart.add(otherRest, pizza, 1));
    }

    @Test
    void testCartRejectsItemOwnedByAnotherRestaurant() {
        addThreeBurgersToCart();
        Restaurant otherRest = new Restaurant(2, "Pizza Time", true);
        MenuItem pizza = new MenuItem(3, "Margarita", 30.0, true);
        otherRest.addMenuItem(pizza);

        assertThrows(IllegalArgumentException.class, () -> cart.add(rest, pizza, 1));
    }

    @Test
    void testCartRejectsZeroAdditionQuantity() {
        addThreeBurgersToCart();

        assertThrows(IllegalArgumentException.class, () -> cart.add(rest, burger, 0));
    }

    @Test
    void testCartRejectsNullRestaurant() {
        addThreeBurgersToCart();

        assertThrows(IllegalArgumentException.class, () -> cart.add(null, burger, 1));
    }

    @Test
    void testClearingEmptyCartKeepsItEmpty() {
        cart.clear();
        assertTrue(cart.isEmpty());
    }

    @Test
    void testCustomerServiceExposesItsDependencies() {
        assertNotNull(new CustomerServices());
        assertNotNull(customerServices.restaurants());
        assertNotNull(customerServices.users());
    }

    @Test
    void testStoredCustomerCoordinatesProduceLocalDeliveryDistance() {
        double dist = CustomerServices.calculateDeliveryDistance(cust);
        assertTrue(dist > 0 && dist < 15.0);
    }

    @Test
    void testDeliveryDistanceRequiresCustomer() {
        assertThrows(IllegalArgumentException.class, () -> CustomerServices.calculateDeliveryDistance(null));
    }

    @Test
    void testCustomerAuthorizationRejectsMissingOrManagerAccount() {
        assertThrows(SecurityException.class, () -> CustomerServices.requireCustomer(null));
        assertThrows(SecurityException.class, () -> CustomerServices.requireCustomer(new User("Raneem", "123", Role.Manger)));
    }

    @Test
    void testEmptyCartQuoteHasZeroTotal() {
        CustomerServices.Quote emptyQuote = customerServices.quote(new ShoppingCart());
        assertEquals(0.0, emptyQuote.total(), 0.001);
    }

    @Test
    void testNonemptyCartQuoteRequiresDeliveryLocation() {
        addThreeBurgersToCart();

        assertThrows(CustomerServices.QuoteUnavailableException.class, () -> customerServices.quote(cart));
    }

    @Test
    void testExpressQuoteIncludesChargeAboveStandard() {
        addThreeBurgersToCart();

        cust.setAddress("Nablus");
        CustomerServices.Quote stdQuote = customerServices.quote(cart, cust, "Standard");
        CustomerServices.Quote expQuote = customerServices.quote(cart, cust, "Express");
        assertTrue(expQuote.total() > stdQuote.total());
    }

    @Test
    void testDefaultCheckoutCreatesStandardOrder() {
        addThreeBurgersToCart();
        ShoppingCart.Snapshot snap = cart.snapshot();

        Order defaultStdOrder = customerServices.checkout(cust, snap, "Nablus");
        assertTrue(defaultStdOrder instanceof StandardOrder);
    }

    @Test
    void testExplicitStandardCheckoutCreatesStandardOrder() {
        addThreeBurgersToCart();

        Order stdOrder = customerServices.checkout(cust, cart.snapshot(), "Nablus", "Standard", null);
        assertTrue(stdOrder instanceof StandardOrder);
    }

    @Test
    void testExpressCheckoutCreatesExpressOrder() {
        addThreeBurgersToCart();

        Order expOrder = customerServices.checkout(cust, cart.snapshot(), "Nablus", "Express", null);
        assertTrue(expOrder instanceof ExpressOrder);
    }

    @Test
    void testScheduledCheckoutCreatesScheduledOrder() {
        addThreeBurgersToCart();

        Order schedOrder = customerServices.checkout(
                cust, cart.snapshot(), "Nablus", "Scheduled", LocalDateTime.now().plusHours(2));
        assertTrue(schedOrder instanceof ScheduledOrder);
    }

    @Test
    void testCustomerCanListOrders() {
        addThreeBurgersToCart();
        Order stdOrder = customerServices.checkout(cust, cart.snapshot(), "Nablus", "Standard", null);

        assertFalse(customerServices.customerOrders().list(cust).isEmpty());
    }

    @Test
    void testCustomerCanCancelOwnPendingOrder() {
        addThreeBurgersToCart();
        Order stdOrder = customerServices.checkout(cust, cart.snapshot(), "Nablus", "Standard", null);

        Order cancelled = customerServices.customerOrders().cancel(cust, stdOrder.getOrderID());
        assertEquals(OrderStatus.CANCELLED, cancelled.getOrderStatus());
    }

    @Test
    void testCustomerCannotCancelMissingOrder() {
        assertThrows(IllegalArgumentException.class, () -> customerServices.cancel(cust, 999999));
    }

    @Test
    void testCustomerCannotCancelAnotherCustomersOrder() {
        addThreeBurgersToCart();
        ShoppingCart.Snapshot snap = cart.snapshot();
        Order defaultStdOrder = customerServices.checkout(cust, snap, "Nablus");
        final User anotherCust = new User("OtherCustomer", "123", Role.Customer);

        assertThrows(SecurityException.class, () -> customerServices.cancel(anotherCust, defaultStdOrder.getOrderID()));
    }

    @Test
    void testManagerServiceExposesItsDependencies() {
        assertNotNull(new ManagerServices());
        assertNotNull(managerServices.restaurantRepository());
        assertNotNull(managerServices.restaurants());
        assertNotNull(managerServices.orderRepository());
        assertNotNull(managerServices.orders());
        assertNotNull(managerServices.driverRepository());
        assertNotNull(managerServices.delivery());
        assertNotNull(managerServices.payments());
        assertNotNull(managerServices.users());
    }

    @Test
    void testManagerAuthorizationRejectsMissingOrCustomerAccount() {
        assertThrows(SecurityException.class, () -> ManagerServices.requireManager(null));
        assertThrows(SecurityException.class, () -> ManagerServices.requireManager(cust));
    }

    @Test
    void testManagerCanListOrders() {
        assertFalse(managerServices.listAllOrders(mgr).isEmpty());
    }

    @Test
    void testManagerCanListRestaurants() {
        assertFalse(managerServices.listAllRestaurants(mgr).isEmpty());
    }

    @Test
    void testManagerCanListDrivers() {
        assertFalse(managerServices.listAllDrivers(mgr).isEmpty());
    }

    @Test
    void testManagerCanCloseAndReopenRestaurant() {
        Restaurant toggled = managerServices.toggleRestaurantOpen(mgr, rest);
        assertFalse(toggled.isOpen());
        toggled = managerServices.toggleRestaurantOpen(mgr, toggled);
        assertTrue(toggled.isOpen());
    }

    @Test
    void testManagerCannotToggleMissingRestaurant() {
        assertThrows(IllegalArgumentException.class, () -> managerServices.toggleRestaurantOpen(mgr, null));
    }

    @Test
    void testManagerCanCreateMenuItem() {
        managerServices.createMenuItem(mgr, 1, new MenuItem(99, "Cheese Fries", 12.0, true));
    }

    @Test
    void testManagerCanCreateDriver() {
        managerServices.createDriver(mgr, new DriverDraft("MOTORCYCLE", "Zaid", true, 4.0, 7.0, 15.0, 0, 0, 0));
    }

    @Test
    void testManagerCanCancelPendingScheduledOrder() {
        addThreeBurgersToCart();
        Order schedOrder = customerServices.checkout(
                cust, cart.snapshot(), "Nablus", "Scheduled", LocalDateTime.now().plusHours(2));

        Order cancelledByMgr = managerServices.cancelOrder(mgr, schedOrder.getOrderID());
        assertEquals(OrderStatus.CANCELLED, cancelledByMgr.getOrderStatus());
    }

    @Test
    void testManagerCannotAdvanceMissingOrder() {
        assertThrows(
                NoSuchElementException.class,
                () -> managerServices.advanceOrderStatus(mgr, 888888, OrderStatus.CONFIRMED));
    }

    @Test
    void testManagerCannotAssignDriverToMissingOrder() {
        assertThrows(
                NoSuchElementException.class,
                () -> managerServices.assignDriver(mgr, 888888, new FastestDriverStrategy()));
    }

    @Test
    void testManagerLifecycleRequiresDriverThenCashBeforeDelivery() {
        addThreeBurgersToCart();
        Order expOrder = customerServices.checkout(cust, cart.snapshot(), "Nablus", "Express", null);
        int oid = expOrder.getOrderID();
        managerServices.applyDynamicPricing(
                mgr, oid, expOrder.getDeliveryDistance(), new PeakHourPricingStrategy());
        managerServices.applyDynamicPricing(
                mgr, oid, expOrder.getDeliveryDistance(), new NormalPricingStrategy());
        managerServices.advanceOrderStatus(mgr, oid, OrderStatus.CONFIRMED);
        managerServices.advanceOrderStatus(mgr, oid, OrderStatus.PREPARING);
        managerServices.advanceOrderStatus(mgr, oid, OrderStatus.READY);

        assertThrows(
                IllegalStateException.class,
                () -> managerServices.advanceOrderStatus(mgr, oid, OrderStatus.OUT_FOR_DELIVERY));
        driverRepo.saveDriver(eligibleDriver);
        managerServices.assignDriver(mgr, oid, new NearestDriverStrategy());
        managerServices.advanceOrderStatus(mgr, oid, OrderStatus.OUT_FOR_DELIVERY);

        assertThrows(
                IllegalStateException.class,
                () -> managerServices.advanceOrderStatus(mgr, oid, OrderStatus.DELIVERED));

        Order readyOrder = managerServices.orderRepository().findById(oid);
        managerServices.recordCashPayment(mgr, oid, readyOrder.getFinalPrice());Order delivered = managerServices.advanceOrderStatus(mgr, oid, OrderStatus.DELIVERED);
        assertEquals(OrderStatus.DELIVERED, delivered.getOrderStatus());
    }

    @Test
    void testRemovingLastCartItemEmptiesCart() {
        addThreeBurgersToCart();

        cart.remove(1);
        assertTrue(cart.isEmpty());
    }


}