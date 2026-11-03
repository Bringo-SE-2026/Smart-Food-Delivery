package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RestaurantServiceTest {
    @BeforeEach
    void resetRestaurants() {
        RestaurantRepository repo = new RestaurantRepository();
        List<Restaurant> list = repo.getAllRestaurants();
        list.clear();

        Restaurant r1 = new Restaurant(1, "Burger King", true);
        r1.setCategory("Fast Food");
        r1.addMenuItem(new MenuItem(1, "Burger", 20.0, true));
        r1.addMenuItem(new MenuItem(2, "Fries", 10.0, false));

        Restaurant r2 = new Restaurant(2, "Pizza Time", false);
        r2.setCategory("Pizza");
        r2.addMenuItem(new MenuItem(3, "Margarita", 30.0, true));

        list.add(r1);
        list.add(r2);
    }


    @Test
    void testGetOpenRestaurants() {
        RestaurantRepository restaurantRepository = new RestaurantRepository();
        RestaurantService restaurantService = new RestaurantService(restaurantRepository);

        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        List<Restaurant> expList = new ArrayList<>();
        expList.add(restaurant);

        List<Restaurant> l = restaurantService.getOpenRestaurants();
        assertEquals(expList.size(), l.size());
        assertEquals(expList.get(0).getId(), l.get(0).getId());
    }

    @Test
    void testNoOpenRestaurants() {
        RestaurantRepository restaurantRepository = new RestaurantRepository();
        RestaurantService restaurantService = new RestaurantService(restaurantRepository);

        List<Restaurant> l = restaurantRepository.getAllRestaurants();
        l.clear();
        l.add(new Restaurant(3, "Pizza Time", false));

        assertTrue(restaurantService.getOpenRestaurants().isEmpty());
    }

    @Test
    void testAvailableMenuForOpenRestaurant() {
        RestaurantRepository restaurantRepository = new RestaurantRepository();
        RestaurantService restaurantService = new RestaurantService(restaurantRepository);

        List<MenuItem> expMenu = new ArrayList<>();
        expMenu.add(new MenuItem(1, "Burger", 20.0, true));

        List<MenuItem> l = restaurantService.getAvailableMenu(1);
        assertEquals(expMenu.size(), l.size());
        assertEquals(expMenu.get(0).getId(), l.get(0).getId());
        assertEquals(expMenu.get(0).getPrice(), l.get(0).getPrice());
    }

    @Test
    void testNoAvailableMenuItems() {
        RestaurantRepository restaurantRepository = new RestaurantRepository();
        RestaurantService restaurantService = new RestaurantService(restaurantRepository);
        List<MenuItem> menu = restaurantRepository.getAllRestaurants().get(0).getMenu();
        menu.remove(0);
        assertTrue(restaurantService.getAvailableMenu(1).isEmpty());
    }

    @Test
    void testClosedRestaurant() {
        RestaurantRepository restaurantRepository = new RestaurantRepository();
        RestaurantService restaurantService = new RestaurantService(restaurantRepository);

        List<MenuItem> l = restaurantService.getAvailableMenu(2);
        assertTrue(l.isEmpty());
    }

    @Test
    void testRestaurantNotFound() {
        RestaurantRepository restaurantRepository = new RestaurantRepository();
        RestaurantService restaurantService = new RestaurantService(restaurantRepository);

        List<MenuItem> l = restaurantService.getAvailableMenu(3);
        assertTrue(l.isEmpty());
    }
}