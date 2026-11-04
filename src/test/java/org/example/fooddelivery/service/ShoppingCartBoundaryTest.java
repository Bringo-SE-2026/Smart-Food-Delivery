package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ShoppingCartBoundaryTest {
    private ShoppingCart cart;
    private Restaurant restaurant;
    private MenuItem meal;
    @BeforeEach void setUp() {
        cart = new ShoppingCart();
        restaurant = new Restaurant(10, "Kitchen", true);
        meal = new MenuItem(10, "Meal", 20, true);
        restaurant.addMenuItem(meal);
    }

    @Test void testClosedRestaurantCannotAddToCart() {
        restaurant.setOpen(false);
        assertThrows(IllegalArgumentException.class, () -> cart.add(restaurant, meal, 1));
        assertTrue(cart.isEmpty());
    }

    @Test void testMissingOrUnavailableItemCannotAddToCart() {
        assertThrows(IllegalArgumentException.class, () -> cart.add(restaurant, null, 1));
        meal = new MenuItem(10, "Meal", 20, false);
        assertThrows(IllegalArgumentException.class, () -> cart.add(restaurant, meal, 1));
        assertTrue(cart.isEmpty());
    }

    @Test void testNonpositiveAndNonfinitePriceCannotMutateCart() {
        for (double bad : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            meal = new MenuItem(10, "Meal", bad, true);
            assertThrows(IllegalArgumentException.class, () -> cart.add(restaurant, meal, 1));
            assertTrue(cart.isEmpty());
        }
    }

    @Test void testChangedPriceRequiresRemovingExistingCartLine() {
        cart.add(restaurant, meal, 2);
        meal = new MenuItem(10, "Meal", 21, true);
        restaurant.getMenu().set(0, meal);
        assertThrows(IllegalStateException.class, () -> cart.add(restaurant, meal, 1));
        assertEquals(2, cart.totalQuantity());
        assertEquals(40, cart.subtotal());
    }

    @Test void testChangedNameRequiresRemovingExistingCartLine() {
        cart.add(restaurant, meal, 2);
        meal = new MenuItem(10, "Renamed", 20, true);
        restaurant.getMenu().set(0, meal);
        assertThrows(IllegalStateException.class, () -> cart.add(restaurant, meal, 1));
        assertEquals("Meal", cart.lines().get(0).name());
    }

    @Test void testRemovingOneOfTwoLinesRetainsRestaurant() {
        MenuItem side = new MenuItem(11, "Side", 10, true);
        restaurant.addMenuItem(side);
        cart.add(restaurant, meal, 1);
        cart.add(restaurant, side, 1);
        cart.remove(meal.getId());
        assertSame(restaurant, cart.restaurant());
        assertEquals(1, cart.totalQuantity());
    }

    @Test void testSnapshotSubmissionIdentityDefaultsAndTrimsExplicitIds() {
        for (String absent : new String[]{null, "", " \t"}) {
            var snapshot = new ShoppingCart.Snapshot(restaurant, List.of(), absent);
            assertFalse(snapshot.submissionId().isBlank());
        }
        assertEquals("submission", new ShoppingCart.Snapshot(restaurant, List.of(), " submission ").submissionId());
    }

    @Test void testBlankCheckoutContextUsesStandardAndIgnoresUnrelatedScheduledTime() {
        cart.add(restaurant, meal, 1);
        var first = cart.checkoutSnapshot(null, null, null);
        var blank = cart.checkoutSnapshot(" ", " ", LocalDateTime.of(2026, 1, 1, 0, 0));
        assertEquals(first.submissionId(), blank.submissionId());
        var scheduledWithoutTime = cart.checkoutSnapshot(" ", "Scheduled", null);
        assertNotEquals(first.submissionId(), scheduledWithoutTime.submissionId());
        assertSame(scheduledWithoutTime, cart.checkoutSnapshot(null, "Scheduled", null));
    }
}
