package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.persistence.RestaurantRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class RestaurantService {
    private final RestaurantRepository restaurantRepository;

    public RestaurantService(RestaurantRepository restaurantRepository) {
        this.restaurantRepository = restaurantRepository;
    }

    public List<Restaurant> getOpenRestaurants() {
        List<Restaurant> restaurantsList = restaurantRepository.getAllRestaurants();
        List<Restaurant> openRestaurants = new ArrayList<>();

        if (restaurantsList != null) {
            for (Restaurant r : restaurantsList) {
                if (r != null && r.isOpen()) {
                    openRestaurants.add(r);
                }
            }
        }
        return openRestaurants;
    }

    public List<MenuItem> getAvailableMenu(int restaurantID) {
        List<Restaurant> restaurantsList = restaurantRepository.getAllRestaurants();
        if (restaurantsList == null) {
            return Collections.emptyList();
        }

        for (Restaurant r : restaurantsList) {
            if (r != null && r.getId() == restaurantID && r.isOpen()) {
                List<MenuItem> menu = r.getMenu();
                if (menu == null) {
                    return Collections.emptyList();
                }

                List<MenuItem> availableMenu = new ArrayList<>();
                for (MenuItem menuItem : menu) {
                    if (menuItem != null && menuItem.isAvailable()) {
                        availableMenu.add(menuItem);
                    }
                }
                return availableMenu;
            }
        }
        return Collections.emptyList();
    }

    /** Matches open restaurants by category, name, or an available menu item. */
    public List<Restaurant> searchOpenRestaurants(String query, String category) {
        String search = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        String selected = category == null ? "All" : category.trim();
        List<Restaurant> results = new ArrayList<>();
        for (Restaurant restaurant : getOpenRestaurants()) {
            String cuisine = restaurant.getCategory() == null ? "" : restaurant.getCategory();
            boolean matchesCategory = selected.isEmpty() || selected.equalsIgnoreCase("All")
                    || cuisine.equalsIgnoreCase(selected);
            boolean matchesQuery = search.isEmpty() || contains(restaurant.getName(), search)
                    || contains(cuisine, search)
                    || getAvailableMenu(restaurant.getId()).stream()
                    .anyMatch(item -> contains(item.getName(), search));
            if (matchesCategory && matchesQuery) results.add(restaurant);
        }
        return results;
    }
    private static boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }
}
