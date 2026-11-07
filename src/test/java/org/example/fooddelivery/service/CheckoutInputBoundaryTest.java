package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.*;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CheckoutInputBoundaryTest {
    private RestaurantRepository restaurants;
    private OrderRepository orders;
    private CustomerServices service;
    private User customer;
    private Restaurant restaurant;
    private MenuItem meal;

    @BeforeEach void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        restaurants = RestaurantRepository.createIsolated();
        orders = spy(OrderRepository.createIsolated());
        service = new CustomerServices(restaurants, orders, UserRepository.createIsolated(), DriverRepository.createIsolated());
        customer = new User("checkout-boundary", "fixture", Role.Customer);
        customer.setAddress("Nablus");
        restaurant = restaurants.findById(1);
        meal = restaurant.getMenu().get(0);
        clearInvocations(orders);
    }

    @AfterEach void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    private ShoppingCart.Snapshot snapshot(MenuItem item, int quantity) {
        return new ShoppingCart.Snapshot(restaurant, List.of(new OrderItem(item, quantity)));
    }

    private void assertNoCreation() {
        verify(orders, never()).allocateOrderId();
        verify(orders, never()).insertOrder(any());
    }

    @Test void testCheckoutRejectsMissingCartRestaurantAndItems() {
        List<ShoppingCart.Snapshot> invalid = Arrays.asList(null,
                new ShoppingCart.Snapshot(null, List.of(new OrderItem(meal, 1))),
                new ShoppingCart.Snapshot(restaurant, List.of()));
        for (var cart : invalid) {
            assertThrows(IllegalArgumentException.class, () -> service.checkout(customer, cart, "Nablus"));
        }
        assertNoCreation();
    }

    @Test void testCheckoutRejectsMissingMenuItemReference() {
        assertThrows(IllegalArgumentException.class,
                () -> service.checkout(customer, snapshot(null, 1), "Nablus"));
        assertNoCreation();
    }

    @Test void testCheckoutRejectsNonpositiveAndNonfiniteSnapshotPrice() {
        for (double price : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            MenuItem invalid = new MenuItem(meal.getId(), meal.getName(), price, true);
            assertThrows(IllegalArgumentException.class,
                    () -> service.checkout(customer, snapshot(invalid, 1), "Nablus"));
        }
        assertNoCreation();
    }

    @Test void testCheckoutRejectsMissingRestaurantAfterSnapshot() {
        Restaurant missing = new Restaurant(999, "Removed", true);
        var cart = new ShoppingCart.Snapshot(missing, List.of(new OrderItem(meal, 1)));
        assertThrows(IllegalArgumentException.class,
                () -> service.checkout(customer, cart, "Nablus"));
        assertNoCreation();
    }

    @Test void testLiveNameChangeInvalidatesSnapshotWithUnchangedPrice() {
        MenuItem stale = new MenuItem(meal.getId(), "Stale name", meal.getPrice(), true);
        assertThrows(IllegalStateException.class,
                () -> service.checkout(customer, snapshot(stale, 1), "Nablus"));
        assertNoCreation();
    }

    @Test void testNullLiveMenuRowsAreSkippedBeforeMatchingSnapshot() {
        restaurant.getMenu().add(0, null);
        Order created = service.checkout(customer, snapshot(meal, 1), "Nablus");
        assertEquals(meal.getId(), created.getOrderItemList().get(0).getMenuItem().getId());
    }

    @Test void testBlankOrderTypeAndSubmissionOverrideUseSnapshotIdentity() {
        var cart = snapshot(meal, 1);
        Order first = service.checkout(customer, cart, "Nablus", " ", null, " ");
        Order retry = service.checkout(customer, cart, "Nablus", null, null, null);
        assertInstanceOf(StandardOrder.class, first);
        assertSame(first, retry);
        verify(orders, times(1)).insertOrder(any());
    }

    @Test void testCustomerIdentityRequiresNonblankUsername() {
        for (String username : Arrays.asList(null, " \t")) {
            customer.setUsername(username);
            assertThrows(SecurityException.class,
                    () -> CustomerServices.requireCustomer(customer));
        }
        assertNoCreation();
    }

    @Test void testInvalidSavedCoordinatesCannotOverrideRecognizedAddress() {
        for (Double[] coordinates : new Double[][]{
                {null, 35.0}, {32.0, null},
                {Double.NaN, 35.0}, {32.0, Double.NaN},
                {-90.1, 35.0}, {90.1, 35.0},
                {32.0, -180.1}, {32.0, 180.1}}) {
            customer.setLatitude(coordinates[0]);
            customer.setLongitude(coordinates[1]);
            assertArrayEquals(new double[]{32.2250, 35.2600},
                    CustomerServices.resolveDestinationCoordinates(customer, "Nablus"), 0.00001);
        }
    }

    @Test void testExplicitCoordinateParsingRejectsBothLatitudeAndLongitudeBounds() {
        for (String address : List.of("-90.1, 0.0", "90.1, 0.0",
                "0.0, -180.1", "0.0, 180.1")) {
            assertNull(CustomerServices.parseRecognizedAddress(address));
        }
        assertArrayEquals(new double[]{0.0, 0.0},
                CustomerServices.parseRecognizedAddress("0.0, 0.0"));
        assertNull(CustomerServices.parseRecognizedAddress(" \t"));
        assertNull(CustomerServices.parseRecognizedAddress(null));
    }

    @Test void testOrphanOrderCannotBeCancelledByUnrelatedCustomer() {
        Order orphan = new StandardOrder(101, null, restaurant, List.of(), 20, 3, "Nablus");
        orders.insertOrder(orphan);
        clearInvocations(orders);
        assertThrows(SecurityException.class, () -> service.cancel(customer, 101));
        assertEquals(OrderStatus.PENDING, orphan.getOrderStatus());
        verify(orders, never()).saveOrder(any());
        assertTrue(service.list(customer).isEmpty());
    }

    @Test void testSavedAddressMayBeBlankWhenResolvingRecognizedReplacement() {
        customer.setAddress(" ");
        assertArrayEquals(new double[]{30.0444, 31.2357},
                CustomerServices.resolveDestinationCoordinates(customer, "Cairo"), 0.00001);
        assertEquals(new CustomerServices.Quote(0, 0, 0),
                service.quote((ShoppingCart) null, customer, null));
    }
}