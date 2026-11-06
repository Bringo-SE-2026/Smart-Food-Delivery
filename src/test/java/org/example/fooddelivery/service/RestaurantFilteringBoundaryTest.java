package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RestaurantFilteringBoundaryTest {
    @Test void testMissingRepositoryResultProducesEmptyRestaurantAndMenuLists() {
        RestaurantRepository repository = mock(RestaurantRepository.class);
        when(repository.getAllRestaurants()).thenReturn(null);
        RestaurantService service = new RestaurantService(repository);
        assertTrue(service.getOpenRestaurants().isEmpty());
        assertTrue(service.getAvailableMenu(1).isEmpty());
    }

    @Test void testNullRowsAndUnavailableMenuEntriesAreIgnored() {
        RestaurantRepository repository = mock(RestaurantRepository.class);
        Restaurant restaurant = new Restaurant(1, "Kitchen", true);
        MenuItem meal = new MenuItem(1, "Meal", 20, true);
        restaurant.getMenu().add(null);
        restaurant.addMenuItem(new MenuItem(2, "Unavailable", 5, false));
        restaurant.addMenuItem(meal);
        when(repository.getAllRestaurants()).thenReturn(Arrays.asList(null, restaurant));
        RestaurantService service = new RestaurantService(repository);
        assertEquals(List.of(restaurant), service.getOpenRestaurants());
        assertEquals(List.of(meal), service.getAvailableMenu(1));
        assertTrue(service.getAvailableMenu(99).isEmpty());
    }

    @Test void testSearchHandlesUnnamedRestaurantsAndCategoryMatches() {
        RestaurantRepository repository = mock(RestaurantRepository.class);
        Restaurant unnamed = new Restaurant(1, null, true, "Pizza", null, null);
        unnamed.addMenuItem(new MenuItem(1, null, 10, true));
        when(repository.getAllRestaurants()).thenReturn(List.of(unnamed));
        RestaurantService service = new RestaurantService(repository);
        assertEquals(List.of(unnamed), service.searchOpenRestaurants("pizza", ""));
        assertTrue(service.searchOpenRestaurants("missing", "All").isEmpty());
        assertTrue(service.searchOpenRestaurants(null, "Burgers").isEmpty());
    }
}