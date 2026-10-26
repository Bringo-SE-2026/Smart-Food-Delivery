package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.presentation.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public class RestaurantRepository {
    private static final Logger LOGGER = Logger.getLogger(RestaurantRepository.class.getName());
    private static final List<Restaurant> sharedRestaurants = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<Restaurant> restaurants;

    public RestaurantRepository() { this(true); }

    public RestaurantRepository(boolean useShared) {
        restaurants = useShared ? sharedRestaurants : new java.util.concurrent.CopyOnWriteArrayList<>();
        if (DatabaseConnection.isConfigured() || !restaurants.isEmpty()) return;
        synchronized (restaurants) {
            if (DatabaseConnection.isConfigured() || !restaurants.isEmpty()) return;
            Restaurant r1 = new Restaurant(1, "Burger King", true, 32.2211, 35.2544);
            r1.setCategory("Fast Food");
            r1.addMenuItem(new MenuItem(1, "Burger", 20.0, true));
            r1.addMenuItem(new MenuItem(2, "Fries", 10.0, false));

            Restaurant r2 = new Restaurant(2, "Pizza Time", false, 32.2225, 35.2560);
            r2.setCategory("Pizza");
            r2.addMenuItem(new MenuItem(3, "Margarita", 30.0, true));

            restaurants.add(r1);
            restaurants.add(r2);
        }
    }

    public List<Restaurant> getAllRestaurants() {
        return restaurants;
    }

    public void syncFromDatabase() {
        if (!DatabaseConnection.isConfigured()) return;
        String sql = "SELECT r.restaurant_id, r.name AS r_name, r.is_open, r.category, r.latitude, r.longitude, " +
                "m.item_id, m.name AS m_name, m.price, m.is_available " +
                "FROM restaurants r " +
                "LEFT JOIN menu_items m ON r.restaurant_id = m.restaurant_id " +
                "ORDER BY r.restaurant_id, m.item_id";

        Map<Integer, Restaurant> loadedMap = new LinkedHashMap<>();

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                int rId = rs.getInt("restaurant_id");
                Restaurant restaurant = loadedMap.get(rId);
                if (restaurant == null) {
                    restaurant = new Restaurant(
                            rId,
                            rs.getString("r_name"),
                            rs.getBoolean("is_open"),
                            rs.getObject("latitude", Double.class),
                            rs.getObject("longitude", Double.class)
                    );
                    String category = rs.getString("category");
                    restaurant.setCategory(category != null ? category : "Uncategorized");
                    loadedMap.put(rId, restaurant);
                }

                int itemId = rs.getInt("item_id");
                if (!rs.wasNull()) {
                    MenuItem item = new MenuItem(
                            itemId,
                            rs.getString("m_name"),
                            rs.getDouble("price"),
                            rs.getBoolean("is_available")
                    );
                    restaurant.addMenuItem(item);
                }
            }

            restaurants.clear();
            restaurants.addAll(loadedMap.values());

        } catch (SQLException e) {
            throw new IllegalStateException("Could not load restaurants.", e);
        }
    }

    public Restaurant findById(int restaurantId) {
        for (Restaurant r : restaurants) {
            if (r != null && r.getId() == restaurantId) {
                return r;
            }
        }
        return null;
    }

    public void saveRestaurant(Restaurant restaurant) {
        if (restaurant == null) return;
        int id = restaurant.getId();
        if (id <= 0) {
            id = restaurants.stream().mapToInt(Restaurant::getId).max().orElse(0) + 1;
        }
        String category = restaurant.getCategory() != null && !restaurant.getCategory().isBlank()
                ? restaurant.getCategory().trim() : "Uncategorized";
        Restaurant saved = new Restaurant(
                id,
                restaurant.getName(),
                restaurant.isOpen(),
                restaurant.getLatitude() != null ? restaurant.getLatitude() : 32.2211,
                restaurant.getLongitude() != null ? restaurant.getLongitude() : 35.2544);
        saved.setCategory(category);
        if (restaurant.getMenu() != null) {
            for (MenuItem m : restaurant.getMenu()) {
                saved.addMenuItem(m);
            }
        }

        String sql = "INSERT INTO restaurants (restaurant_id, name, is_open, category, latitude, longitude) VALUES (?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (restaurant_id) DO UPDATE SET name = EXCLUDED.name, is_open = EXCLUDED.is_open, " +
                "category = EXCLUDED.category, latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude";
        if (DatabaseConnection.isConfigured()) {
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setInt(1, id);
                stmt.setString(2, saved.getName());
                stmt.setBoolean(3, saved.isOpen());
                stmt.setString(4, category);
                if (saved.getLatitude() == null) stmt.setNull(5, java.sql.Types.DOUBLE);
                else stmt.setDouble(5, saved.getLatitude());
                if (saved.getLongitude() == null) stmt.setNull(6, java.sql.Types.DOUBLE);
                else stmt.setDouble(6, saved.getLongitude());
                stmt.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("Could not save restaurant.", e);
            }
        }
        boolean replaced = false;
        for (int i = 0; i < restaurants.size(); i++) {
            if (restaurants.get(i).getId() == id) {
                restaurants.set(i, saved);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            restaurants.add(saved);
        }

    }

    public void saveMenuItem(int restaurantId, MenuItem item) {
        if (item == null) return;
        Restaurant r = findById(restaurantId);
        int itemId = item.getId();
        if (itemId <= 0) {
            int maxId = 0;
            for (Restaurant rest : restaurants) {
                if (rest.getMenu() != null) {
                    for (MenuItem m : rest.getMenu()) {
                        if (m.getId() > maxId) maxId = m.getId();
                    }
                }
            }
            itemId = maxId + 1;
        }
        MenuItem savedItem = new MenuItem(itemId, item.getName(), item.getPrice(), item.isAvailable());
        String sql = "INSERT INTO menu_items (item_id, restaurant_id, name, price, is_available) VALUES (?, ?, ?, ?, ?) " +
                "ON CONFLICT (item_id) DO UPDATE SET restaurant_id = EXCLUDED.restaurant_id, name = EXCLUDED.name, " +
                "price = EXCLUDED.price, is_available = EXCLUDED.is_available";
        if (DatabaseConnection.isConfigured()) {
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setInt(1, itemId);
                stmt.setInt(2, restaurantId);
                stmt.setString(3, savedItem.getName());
                stmt.setDouble(4, savedItem.getPrice());
                stmt.setBoolean(5, savedItem.isAvailable());
                stmt.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("Could not save menu item.", e);
            }
        }
        if (r != null) {
            List<MenuItem> menu = r.getMenu();
            boolean updated = false;
            for (int i = 0; i < menu.size(); i++) {
                if (menu.get(i).getId() == itemId) {
                    menu.set(i, savedItem);
                    updated = true;
                    break;
                }
            }
            if (!updated) {
                r.addMenuItem(savedItem);
            }
        }

    }
}
