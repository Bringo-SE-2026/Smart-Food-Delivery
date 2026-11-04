package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class ShoppingCartSubmissionTest {
    private ShoppingCart cart;
    private Restaurant restaurant;
    private MenuItem meal;

    @BeforeEach
    void setUp() {
        cart = new ShoppingCart();
        restaurant = new Restaurant(10, "Kitchen", true, "Food", 32.2, 35.2);
        meal = new MenuItem(10, "Meal", 20, true);
        restaurant.addMenuItem(meal);
        cart.add(restaurant, meal, 1);
    }

    @Test
    void testEquivalentCheckoutContextReusesSnapshot() {
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus", "Standard", null);

        ShoppingCart.Snapshot retry = cart.checkoutSnapshot(" Nablus ", "standard", null);

        assertSame(first, retry);
        assertEquals(first.submissionId(), cart.currentSubmissionId());
        assertEquals(1, retry.items().get(0).getQuantity());
    }

    @Test
    void testQuantityEditStartsANewSubmission() {
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus");

        cart.setQuantity(meal.getId(), 2);
        ShoppingCart.Snapshot changed = cart.checkoutSnapshot("Nablus");

        assertNotEquals(first.submissionId(), changed.submissionId());
        assertEquals(1, first.items().get(0).getQuantity());
        assertEquals(2, changed.items().get(0).getQuantity());
    }

    @Test
    void testAddressEditStartsANewSubmission() {
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus");

        ShoppingCart.Snapshot changed = cart.checkoutSnapshot("Rafidia");

        assertNotEquals(first.submissionId(), changed.submissionId());
        assertSame(changed, cart.checkoutSnapshot("Rafidia"));
    }

    @Test
    void testOrderTypeEditStartsANewSubmission() {
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus", "Standard", null);

        ShoppingCart.Snapshot changed = cart.checkoutSnapshot("Nablus", "Express", null);

        assertNotEquals(first.submissionId(), changed.submissionId());
        assertSame(changed, cart.checkoutSnapshot("Nablus", "Express", null));
    }

    @Test
    void testScheduledTimeEditStartsANewSubmission() {
        LocalDateTime time = LocalDateTime.of(2030, 1, 2, 12, 0);
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus", "Scheduled", time);

        ShoppingCart.Snapshot changed = cart.checkoutSnapshot("Nablus", "Scheduled", time.plusHours(1));

        assertNotEquals(first.submissionId(), changed.submissionId());
        assertSame(changed, cart.checkoutSnapshot("Nablus", "Scheduled", time.plusHours(1)));
    }

    @Test
    void testExplicitNewAttemptInvalidatesOnlyCheckoutIdentity() {
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus");

        cart.invalidateCheckoutSubmission();

        assertNull(cart.currentSubmissionId());
        assertEquals(1, cart.totalQuantity());
        assertEquals(20, cart.subtotal());
        assertNotEquals(first.submissionId(), cart.checkoutSnapshot("Nablus").submissionId());
    }

    @Test
    void testCrossRestaurantRejectionPreservesCartAndRetryIdentity() {
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus");
        Restaurant other = new Restaurant(11, "Other", true);
        MenuItem otherMeal = new MenuItem(11, "Other meal", 30, true);
        other.addMenuItem(otherMeal);

        assertThrows(IllegalStateException.class, () -> cart.add(other, otherMeal, 3));

        assertSame(restaurant, cart.restaurant());
        assertEquals(1, cart.totalQuantity());
        assertEquals(20, cart.subtotal());
        assertSame(first, cart.checkoutSnapshot("Nablus"));
    }

    @Test
    void testClearingCartInvalidatesRetryAndRejectsEmptyCheckout() {
        cart.checkoutSnapshot("Nablus");

        cart.clear();

        assertNull(cart.currentSubmissionId());
        assertTrue(cart.isEmpty());
        assertNull(cart.restaurant());
        assertThrows(IllegalStateException.class, () -> cart.checkoutSnapshot("Nablus"));
    }
}
