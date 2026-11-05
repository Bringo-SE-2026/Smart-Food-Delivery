package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RestaurantLocationTest {
    private RestaurantRepository restaurants;
    private ManagerServices service;
    private final User manager = new User("manager", "pass", Role.Manger);

    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        restaurants = spy(new RestaurantRepository(false));
        service = new ManagerServices(restaurants, new OrderRepository(false),
                new DriverRepository(false), new UserRepository(false));
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    @Test
    void missingLocationIsRejectedBeforeStorage() {
        assertThrows(IllegalArgumentException.class, () -> service.saveRestaurant(manager,
                new Restaurant(91, "New restaurant", true)));
        assertNull(restaurants.findById(91));
        verify(restaurants, never()).saveRestaurant(any());
    }

    @Test
    void partialAndInvalidCoordinatesAreRejected() {
        for (Double[] coordinates : new Double[][]{{null,35.2},{32.2,null},{Double.NaN,35.2},
                {32.2,Double.POSITIVE_INFINITY},{91.0,35.2},{32.2,-181.0}}) {
            Restaurant draft = mock(Restaurant.class);
            when(draft.getName()).thenReturn("Valid restaurant");
            when(draft.getLatitude()).thenReturn(coordinates[0]);
            when(draft.getLongitude()).thenReturn(coordinates[1]);
            assertThrows(IllegalArgumentException.class, () -> service.saveRestaurant(manager, draft));
        }
        verify(restaurants, never()).saveRestaurant(any());
    }

    @Test
    void validLocationIsSavedAndCanBeChanged() {
        Restaurant restaurant = new Restaurant(91,"New restaurant",true,"Food",32.22112345,35.25445678);
        service.createRestaurant(manager, restaurant);
        assertEquals(32.22112345, restaurants.findById(91).getLatitude());
        restaurant.setLatitude(32.225);
        service.saveRestaurant(manager, restaurant);
        assertEquals(32.225, restaurants.findById(91).getLatitude());
        assertEquals(35.25445678, restaurants.findById(91).getLongitude());
    }

    @Test
    void legacyRestaurantCanBeRepairedWithoutChangingItsIdentity() {
        restaurants.createRestaurant(new Restaurant(92,"Old restaurant",true));
        Restaurant repaired = restaurants.findById(92).copy();
        repaired.setLatitude(32.2211);
        repaired.setLongitude(35.2544);
        Restaurant saved = service.saveRestaurant(manager,repaired);
        assertEquals(92,saved.getId());
        assertTrue(CustomerServices.hasUsableRestaurantCoordinates(saved));
    }

    @Test
    void customerCannotChangeRestaurantLocation() {
        User customer = new User("customer","pass",Role.Customer);
        assertThrows(SecurityException.class, () -> service.saveRestaurant(customer,
                new Restaurant(91,"New restaurant",true,"Food",32.22,35.25)));
        verify(restaurants, never()).saveRestaurant(any());
    }
}