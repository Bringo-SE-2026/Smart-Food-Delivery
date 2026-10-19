package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;

import java.util.ArrayList;
import java.util.List;

public class RestaurantRepository {
    private List<Restaurant> restaurants = new ArrayList<>();

    public RestaurantRepository() {
        Restaurant r1 = new Restaurant(1, "Burger King", true);
        r1.setCategory("Fast Food");

        r1.addMenuItem(new MenuItem(1, "Burger", 20.0, true));
        r1.addMenuItem(new MenuItem(2, "Fries", 10.0, false));

        Restaurant r2 = new Restaurant(2, "Pizza Time", false);
        r2.setCategory("Pizza");

        r2.addMenuItem(new MenuItem(3, "Margarita", 30.0, true));

        restaurants.add(r1);
        restaurants.add(r2);
    }

    public List<Restaurant> getAllRestaurants() {
        return restaurants;
    }
}