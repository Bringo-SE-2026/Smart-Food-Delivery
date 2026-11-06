package org.example.fooddelivery.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RestaurantValueContractTest {
    @Test void testMissingAndBlankCategoryUseUncategorized() {
        Restaurant restaurant = new Restaurant(1, "Kitchen", true, null, null, null);
        assertEquals("Uncategorized", restaurant.getCategory());
        restaurant.setCategory(" \t");
        assertEquals("Uncategorized", restaurant.getCategory());
        restaurant.setCategory(null);
        assertEquals("Uncategorized", restaurant.getCategory());
    }

    @Test void testCopySkipsNullMenuEntriesAndDoesNotShareMutableItems() {
        Restaurant restaurant = new Restaurant(1, "Kitchen", true, "Meals", 0.0, 0.0);
        MenuItem meal = new MenuItem(2, "Meal", 12, true);
        restaurant.addMenuItem(null);
        restaurant.addMenuItem(meal);
        restaurant.getMenu().add(null);
        Restaurant copy = restaurant.copy();
        assertEquals(1, copy.getMenu().size());
        assertNotSame(meal, copy.getMenu().get(0));
        copy.getMenu().clear();
        assertEquals(2, restaurant.getMenu().size());
        assertEquals("Meal", meal.getName());
        assertEquals(0.0, copy.getLatitude());
        assertEquals(0.0, copy.getLongitude());
    }

    @Test void testLatitudeRejectsBothBoundsAndNonfiniteValuesWithoutMutation() {
        Restaurant restaurant = new Restaurant(1, "Kitchen", true, 10.0, 20.0);
        for (double bad : new double[]{-90.1, 90.1, Double.NaN, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> restaurant.setLatitude(bad));
            assertEquals(10.0, restaurant.getLatitude());
        }
    }

    @Test void testLongitudeRejectsBothBoundsAndNonfiniteValuesWithoutMutation() {
        Restaurant restaurant = new Restaurant(1, "Kitchen", true, 10.0, 20.0);
        for (double bad : new double[]{-180.1, 180.1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> restaurant.setLongitude(bad));
            assertEquals(20.0, restaurant.getLongitude());
        }
    }

    @Test void testRoleAliasesAndUnknownRoleHaveDocumentedDefaults() {
        for (String manager : new String[]{"manager", "manger", "ADMIN", " Administrator "}) {
            assertEquals(Role.Manger, Role.fromString(manager));
        }
        for (String customer : new String[]{null, "", " ", "CUSTOMER", "client", "user", "unrecognized"}) {
            assertEquals(Role.Customer, Role.fromString(customer));
        }
    }

    @Test void testIdFreeDraftDefaultsNullTypeToStandardDriver() {
        Driver driver = new DriverDraft(null, "Driver", true, 0, 0, 0, 0, 0, 0).withId(7);
        assertEquals(Driver.class, driver.getClass());
        assertEquals(7, driver.getDriverID());
        assertTrue(driver.isAvailable());
        assertFalse(driver.canDeliver(null));
    }
}