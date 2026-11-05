package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DeliveryQuoteTest {
    private RestaurantRepository restaurants;
    private OrderRepository orders;
    private UserRepository users;
    private CustomerServices service;
    private Restaurant restaurant;
    private MenuItem item;
    private User customer;
    private ShoppingCart cart;

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        NotificationRepository.resetSharedStorage();
        restaurants = spy(new RestaurantRepository(false));
        orders = spy(new OrderRepository(false));
        users = spy(new UserRepository(false));
        service = new CustomerServices(restaurants, orders, users, new DriverRepository(false));
        restaurant = restaurants.findById(1);
        item = restaurant.getMenu().get(0);
        customer = new User("quote-customer", "pass", Role.Customer, "Customer", "059", 32.2211, 35.2544);
        customer.setAddress("Nablus");
        cart = new ShoppingCart();
        cart.add(restaurant, item, 2);
        clearInvocations(restaurants, orders, users);
    }
    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
        NotificationRepository.resetSharedStorage();
    }

    @Test void missingOrCorruptRestaurantCoordinatesNeverProduceAnOrdinaryQuote() {
        restaurant.setLatitude(null);
        assertThrows(CustomerServices.QuoteUnavailableException.class, () -> service.quote(cart, customer, "Standard"));
        assertEquals(40, cart.subtotal());
        for (Double[] coords : new Double[][]{{null, 35.2}, {32.2, null}, {Double.NaN, 35.2},
                {32.2, Double.POSITIVE_INFINITY}, {91.0, 35.2}, {32.2, -181.0}}) {
            Restaurant legacy = mock(Restaurant.class);
            when(legacy.getLatitude()).thenReturn(coords[0]);
            when(legacy.getLongitude()).thenReturn(coords[1]);
            var ex = assertThrows(CustomerServices.QuoteUnavailableException.class,
                    () -> service.quote(legacy, 40, customer, "Standard", "Nablus"));
            assertTrue(ex.getMessage().contains("restaurant"));
        }
    }

    @Test void blankNullMalformedAndUnresolvableExplicitAddressesDoNotUseProfileLocation() {
        for (String address : new String[]{null, "", "  ", "x", "12345", "Unknown Custom Street 42",
                "Location: 91.000, 35.200", "Location: NaN, Infinity"}) {
            assertThrows(CustomerServices.QuoteUnavailableException.class,
                    () -> service.quote(cart, customer, "Standard", address));
        }
        assertEquals(40, cart.subtotal());
        assertEquals("Nablus", customer.getAddress());
        assertEquals(32.2211, customer.getLatitude());
        assertEquals(35.2544, customer.getLongitude());
    }

    @Test void overloadsOnlyUseProfileWhenAddressIsOmittedDeliberately() {
        assertEquals(service.quote(cart, customer, "Standard", "Nablus"), service.quote(cart, customer, "Standard"));
        assertThrows(CustomerServices.QuoteUnavailableException.class, () -> service.quote(cart));
        assertThrows(CustomerServices.QuoteUnavailableException.class,
                () -> service.quote(cart, customer, "Standard", ""));
        customer.setAddress(" ");
        assertThrows(CustomerServices.QuoteUnavailableException.class, () -> service.quote(cart, customer, "Standard"));
    }

    @Test void unchangedProfileAddressUsesStoredCoordinatesRatherThanRecognizedCityCenter() {
        customer.setLatitude(32.24);
        customer.setLongitude(35.27);
        double actual = CustomerServices.calculateDeliveryDistance(customer, restaurant, customer.getAddress());
        var quote = service.quote(cart, customer, "Standard");
        assertEquals(ShoppingCart.roundMoney(40 + actual * 1.5), quote.total());
        customer.setLatitude(32.55);
        assertThrows(CustomerServices.QuoteUnavailableException.class, () -> service.quote(cart, customer, "Standard"));
    }

    @Test void recognizedAndExplicitReplacementLocationsIgnoreOldStoredCoordinates() {
        for (String address : List.of("Rafidia, Nablus", "Pinned location: 32.2240, 35.2500")) {
            double actual = CustomerServices.calculateDeliveryDistance(customer, restaurant, address);
            var quote = service.quote(cart, customer, "Standard", address);
            assertEquals(ShoppingCart.roundMoney(40 + actual * 1.5), quote.total());
            assertEquals(service.quote(restaurant, cart.subtotal(), customer, "Standard", address), quote);
        }
        var recognizedWithoutProfile = service.quote(cart, null, "Standard", "Nablus");
        assertTrue(recognizedWithoutProfile.total() > 40);
        assertThrows(CustomerServices.QuoteUnavailableException.class,
                () -> service.quote(cart, customer, "Standard", "Cairo"));
    }

    @Test void standardScheduledAndExpressPreserveMinimumDistanceRoundingAndSingleExpressFee() {
        assertEquals(0.5, CustomerServices.calculateDeliveryDistance(customer, restaurant, "Nablus"));
        var standard = service.quote(cart, customer, "Standard");
        var scheduled = service.quote(cart, customer, "Scheduled");
        var express = service.quote(cart, customer, "Express");
        assertEquals(new CustomerServices.Quote(40, 0.75, 40.75), standard);
        assertEquals(standard, scheduled);
        assertEquals(new CustomerServices.Quote(40, 5.75, 45.75), express);
        customer.setLatitude(32.23456);
        customer.setLongitude(35.26789);
        double distance = CustomerServices.calculateDeliveryDistance(customer, restaurant, "Nablus");
        var rounded = service.quote(cart, customer, "Standard");
        assertEquals(ShoppingCart.roundMoney(40 + distance * 1.5), rounded.total());
        assertEquals(ShoppingCart.roundMoney(rounded.total() - 40), rounded.deliveryFee());
    }

    @Test void emptyCartHasZeroAmountsWithoutResolvingLocationOrChargingExpressFee() {
        for (String type : List.of("Standard", "Express", "Scheduled")) {
            assertEquals(new CustomerServices.Quote(0, 0, 0), service.quote(new ShoppingCart(), null, type, ""));
        }
        assertEquals(new CustomerServices.Quote(0, 0, 0), service.quote(null));
        verifyNoInteractions(restaurants, orders, users);
    }

    @Test void invalidToValidRecoveryAlsoWorksAfterCartEdits() {
        assertThrows(CustomerServices.QuoteUnavailableException.class,
                () -> service.quote(cart, customer, "Standard", "Unknown street"));
        var fixed = service.quote(cart, customer, "Standard", "Nablus");
        assertEquals(40.75, fixed.total());
        cart.setQuantity(item.getId(), 3);
        assertThrows(CustomerServices.QuoteUnavailableException.class,
                () -> service.quote(cart, customer, "Standard", ""));
        assertEquals(60.75, service.quote(cart, customer, "Standard", "Nablus").total());
        restaurant.setLongitude(null);
        assertThrows(CustomerServices.QuoteUnavailableException.class, () -> service.quote(cart, customer, "Standard"));
        restaurant.setLongitude(35.2544);
        assertEquals(60.75, service.quote(cart, customer, "Standard").total());
    }

    @Test void quoteDoesNotAllocateIdsPersistNotifyMutateProfileOrChangeSubmissionIdentity() {
        AtomicInteger notifications = new AtomicInteger();
        service.orders().addObserver(o -> notifications.incrementAndGet());
        List<ShoppingCart.Line> before = cart.lines();
        assertNull(cart.currentSubmissionId());
        service.quote(cart, customer, "Express", "Rafidia, Nablus");
        assertNull(cart.currentSubmissionId());
        var snapshot = cart.checkoutSnapshot("Nablus");
        String id = cart.currentSubmissionId();
        service.quote(cart, customer, "Scheduled", "Pinned location: 32.2240, 35.2500");
        assertThrows(CustomerServices.QuoteUnavailableException.class,
                () -> service.quote(cart, customer, "Standard", "Unknown street"));
        assertEquals(id, cart.currentSubmissionId());
        assertSame(snapshot, cart.checkoutSnapshot("Nablus"));
        assertEquals(before, cart.lines());
        assertEquals("Nablus", customer.getAddress());
        assertEquals(32.2211, customer.getLatitude());
        assertEquals(35.2544, customer.getLongitude());
        assertEquals(0, notifications.get());
        verifyNoInteractions(restaurants, orders, users);
    }
    @Test void quoteAndCheckoutUseTheSameUnroundedDeliveryZoneBoundary() {
        Restaurant boundary = new Restaurant(88, "Boundary", true, "Food", 0.0, 0.0);
        MenuItem boundaryItem = new MenuItem(88, item.getName(), item.getPrice(), item.isAvailable());
        boundary.addMenuItem(boundaryItem);
        restaurants.createRestaurant(boundary);
        ShoppingCart edgeCart = new ShoppingCart();
        edgeCart.add(boundary, boundaryItem, 2);
        customer.setAddress("Stored pin");
        customer.setLongitude(0.0);
        for (double km : new double[]{14.9999, 15.004}) {
            customer.setLatitude(Math.toDegrees(km / 6371.0));
            double actual = CustomerServices.calculateDeliveryDistance(customer, boundary, "Stored pin");
            if (km < 15) {
                assertTrue(actual < 15);
                assertTrue(service.quote(edgeCart, customer, "Standard").total() > 40);
                assertNotNull(service.checkout(customer, edgeCart.checkoutSnapshot("Stored pin"), "Stored pin"));
            } else {
                assertTrue(actual > 15 && actual < 15.005);
                assertEquals(15.0, ShoppingCart.roundMoney(actual));
                assertThrows(CustomerServices.QuoteUnavailableException.class,
                        () -> service.quote(edgeCart, customer, "Standard"));
                assertThrows(IllegalArgumentException.class,
                        () -> service.checkout(customer, edgeCart.snapshot(), "Stored pin"));
            }
        }
        customer.setLatitude(Math.nextDown(Math.toDegrees(15.0 / 6371.0)));
        double atBoundary = CustomerServices.calculateDeliveryDistance(customer, boundary, "Stored pin");
        assertEquals(15.0, atBoundary, 1e-12);
        assertTrue(atBoundary <= 15.0);
        assertDoesNotThrow(() -> service.quote(edgeCart, customer, "Standard"));
    }

    @Test void validPreviewDoesNotBypassAuthoritativeCheckoutMenuAndRestaurantValidation() {
        service.quote(cart, customer, "Standard");
        ShoppingCart.Snapshot snapshot = cart.checkoutSnapshot("Nablus");
        restaurant.setOpen(false);
        assertThrows(IllegalArgumentException.class, () -> service.checkout(customer, snapshot, "Nablus"));
        restaurant.setOpen(true);
        restaurant.getMenu().removeIf(menuItem -> menuItem.getId() == item.getId());
        restaurant.addMenuItem(new MenuItem(item.getId(), item.getName(), item.getPrice(), false));
        assertThrows(IllegalArgumentException.class, () -> service.checkout(customer, snapshot, "Nablus"));
        restaurant.getMenu().removeIf(menuItem -> menuItem.getId() == item.getId());
        restaurant.addMenuItem(new MenuItem(item.getId(), item.getName(), 21, true));
        assertThrows(IllegalStateException.class, () -> service.checkout(customer, snapshot, "Nablus"));
        verify(orders, never()).allocateOrderId();
        verify(orders, never()).insertOrder(any());
        verify(users, never()).updateUser(any());
    }

    @Test
    void testValidScheduledQuoteDoesNotAuthorizePastDeliveryTime() {
        var snapshot = cart.checkoutSnapshot("Nablus", "Scheduled", LocalDateTime.now().minusHours(1));

        assertEquals(service.quote(cart, customer, "Standard"), service.quote(cart, customer, "Scheduled"));
        assertThrows(IllegalArgumentException.class,
                () -> service.checkout(customer, snapshot, "Nablus", "Scheduled", LocalDateTime.now().minusHours(1)));
        verify(orders, never()).allocateOrderId();
        verify(orders, never()).insertOrder(any());
    }

    @Test
    void testValidSmallQuoteDoesNotAuthorizeBelowMinimumCheckout() {
        MenuItem cheap = new MenuItem(50, "Water", 5, true);
        restaurant.addMenuItem(cheap);
        ShoppingCart small = new ShoppingCart();
        small.add(restaurant, cheap, 1);

        assertEquals(5.75, service.quote(small, customer, "Standard").total());
        assertThrows(IllegalArgumentException.class,
                () -> service.checkout(customer, small.checkoutSnapshot("Nablus"), "Nablus"));
        verify(orders, never()).allocateOrderId();
        verify(orders, never()).insertOrder(any());
    }

}
