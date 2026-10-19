package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RestaurantSearchTest {
    private RestaurantRepository repository;
    private RestaurantService service;
    @BeforeEach
    void setUp() {
        repository = new RestaurantRepository();
        service = new RestaurantService(repository);
    }
    @Test
    void findsRestaurantNamesIgnoringCaseAndWhitespace() {
        assertEquals(1, service.searchOpenRestaurants("  BURGER KING  ", "All").size());
    }
    @Test
    void findsAvailableDishes() {
        repository.getAllRestaurants().get(0).addMenuItem(new MenuItem(8, "Onion Rings", 12, true));
        assertEquals(1, service.searchOpenRestaurants("ONION", "All").size());
    }
    @Test
    void unavailableDishesDoNotProduceResults() {
        assertTrue(service.searchOpenRestaurants("Fries", "All").isEmpty());
    }
    @Test
    void closedRestaurantsDoNotProduceResults() {
        assertTrue(service.searchOpenRestaurants("Margarita", "All").isEmpty());
    }
    @Test
    void combinesCategoryWithSearch() {
        assertTrue(service.searchOpenRestaurants("Burger", "Pizza").isEmpty());
        assertEquals(1, service.searchOpenRestaurants("Burger", "fast food").size());
    }
    @Test
    void nullFiltersShowOpenRestaurants() {
        assertEquals(1, service.searchOpenRestaurants(null, null).size());
    }
}
