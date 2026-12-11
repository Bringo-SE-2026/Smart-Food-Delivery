package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.presentation.UserErrorMessages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RestaurantValidationOrderTest {
    private RestaurantRepository restaurants;
    private ManagerServices service;
    private List<Restaurant> before;
    private final User manager = new User("manager", "pass", Role.Manger);

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        restaurants = spy(new RestaurantRepository(false));
        service = new ManagerServices(restaurants, new OrderRepository(false),
                new DriverRepository(false), new UserRepository(false));
        before = restaurants.snapshotRestaurants();
        clearInvocations(restaurants);
        DatabaseConnection.setConnectionSupplier(() -> {
            throw new AssertionError("Field validation must precede connection/sequence/write access");
        });
    }

    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    private void submit(boolean creating, User user, Restaurant draft) {
        if (creating) service.createRestaurant(user, draft); else service.saveRestaurant(user, draft);
    }

    private static Restaurant draft(String name, Double lat, Double lon) {
        Restaurant value = mock(Restaurant.class);
        when(value.getName()).thenReturn(name);
        when(value.getLatitude()).thenReturn(lat); when(value.getLongitude()).thenReturn(lon);
        when(value.hasUsableCoordinates()).thenCallRealMethod();
        return value;
    }

    private void assertStorageUnchanged() {
        var after = restaurants.snapshotRestaurants(); assertEquals(before.size(), after.size());
        for (int i = 0; i < before.size(); i++) {
            Restaurant a = before.get(i), b = after.get(i);
            assertEquals(a.getId(), b.getId()); assertEquals(a.getName(), b.getName());
            assertEquals(a.isOpen(), b.isOpen()); assertEquals(a.getCategory(), b.getCategory());
            assertEquals(a.getLatitude(), b.getLatitude()); assertEquals(a.getLongitude(), b.getLongitude());
            assertEquals(a.getMenu().size(), b.getMenu().size());
            for (int j = 0; j < a.getMenu().size(); j++) {
                var x = a.getMenu().get(j); var y = b.getMenu().get(j);
                assertEquals(x.getId(), y.getId()); assertEquals(x.getName(), y.getName());
                assertEquals(x.getPrice(), y.getPrice()); assertEquals(x.isAvailable(), y.isAvailable());
            }
        }
    }

    @Test void blankNamesWinOverMissingInvalidCoordinatesAndOtherFieldsForCreateAndEdit() {
        for (boolean creating : new boolean[]{true, false}) {
            for (String name : Arrays.asList(null, "", "  \t\n")) {
                for (Double[] coords : new Double[][]{{null,null},{null,35.2},{32.2,null},
                        {Double.NaN,35.2},{32.2,Double.POSITIVE_INFINITY},{91.0,35.2},{32.2,-181.0}}) {
                    Restaurant value = draft(name, coords[0], coords[1]);
                    IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                            () -> submit(creating, manager, value));
                    assertEquals("Restaurant name must not be blank.", failure.getMessage());
                    assertEquals("Restaurant name must not be blank.",
                            UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE));
                    verify(value, never()).getLatitude(); verify(value, never()).getLongitude();
                    verify(value, never()).getId(); verify(value, never()).getCategory();
                    verify(value, never()).isOpen(); verify(value, never()).getMenu();
                }
            }
        }
        verifyNoInteractions(restaurants); assertStorageUnchanged();
    }

    @Test void validNameStillReachesLocationValidationBeforeStorageForCreateAndEdit() {
        for (boolean creating : new boolean[]{true, false}) {
            for (Double[] coords : new Double[][]{{null,null},{null,35.2},{32.2,null},
                    {Double.NaN,35.2},{32.2,Double.NEGATIVE_INFINITY},{91.0,35.2},{32.2,-181.0}}) {
                Restaurant value = draft("Valid restaurant", coords[0], coords[1]);
                IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                        () -> submit(creating, manager, value));
                assertEquals("Select a valid restaurant location before saving.", failure.getMessage());
                verify(value, atLeastOnce()).getLatitude();
            }
        }
        verifyNoInteractions(restaurants); assertStorageUnchanged();
    }

    @Test void authorizationPrecedesAllFieldReadsForBothCreationAndEditing() {
        for (boolean creating : new boolean[]{true, false}) {
            for (User user : Arrays.asList(null, new User("customer", "pass", Role.Customer),
                    new User(" ", "pass", Role.Manger))) {
                Restaurant value = mock(Restaurant.class);
                SecurityException failure = assertThrows(SecurityException.class,
                        () -> submit(creating, user, value));
                assertEquals("Please sign in with a manager account.", failure.getMessage());
                verifyNoInteractions(value);
            }
        }
        verifyNoInteractions(restaurants); assertStorageUnchanged();
    }

    @Test void failedFieldValidationDoesNotReserveAnIdAndValidCreationStillUsesTheBackend() {
        Restaurant blank = new Restaurant(0, "  ", true);
        assertThrows(IllegalArgumentException.class, () -> service.createRestaurant(manager, blank));
        assertEquals("  ", blank.getName()); assertNull(blank.getLatitude()); assertNull(blank.getLongitude());
        verifyNoInteractions(restaurants); assertStorageUnchanged();
        DatabaseConnection.resetConnectionState();
        Restaurant valid = new Restaurant(0, "Valid", true, "Food", 32.22, 35.25);
        Restaurant created = service.createRestaurant(manager, valid);
        assertEquals(3, created.getId()); assertEquals(0, valid.getId());
        assertEquals("Valid", restaurants.findById(3).getName());
    }

    @Test void repositoryNameAndIdentityValidationRemainIntactWithoutDatabaseAccess() {
        for (String name : Arrays.asList(null, "", " \t")) {
            IllegalArgumentException creation = assertThrows(IllegalArgumentException.class,
                    () -> restaurants.createRestaurant(new Restaurant(90, name, true, 32.22, 35.25)));
            IllegalArgumentException update = assertThrows(IllegalArgumentException.class,
                    () -> restaurants.saveRestaurant(new Restaurant(1, name, true, 32.22, 35.25)));
            assertEquals("Restaurant name must not be blank.", creation.getMessage());
            assertEquals("Restaurant name must not be blank.", update.getMessage());
        }
        assertEquals("Restaurant ID must be positive.", assertThrows(IllegalArgumentException.class,
                () -> service.createRestaurant(manager, new Restaurant(-1, "Valid", true, 32.22, 35.25))).getMessage());
        assertEquals("Restaurant ID must be positive.", assertThrows(IllegalArgumentException.class,
                () -> service.saveRestaurant(manager, new Restaurant(0, "Valid", true, 32.22, 35.25))).getMessage());
        assertStorageUnchanged();
    }
}