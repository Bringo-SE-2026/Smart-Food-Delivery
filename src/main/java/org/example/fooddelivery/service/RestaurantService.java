package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.persistence.RestaurantRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
}