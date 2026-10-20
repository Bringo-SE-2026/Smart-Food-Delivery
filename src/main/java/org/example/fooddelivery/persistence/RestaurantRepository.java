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
    private final List<Restaurant> restaurants = new ArrayList<>();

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


    public void syncFromDatabase() {
        String sql = "SELECT r.restaurant_id, r.name AS r_name, r.is_open, r.category, " +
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
                            rs.getBoolean("is_open")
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

            if (!loadedMap.isEmpty()) {
                restaurants.clear();
                restaurants.addAll(loadedMap.values());
            }

        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Could not sync restaurants from Neon DB, using local data: {0}", e.getMessage());
        }
    }
}