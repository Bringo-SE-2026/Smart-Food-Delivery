package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;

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
    private final boolean shared;

    public RestaurantRepository() { this(true); }

    public RestaurantRepository(boolean useShared) {
        shared = useShared;
        restaurants = useShared ? sharedRestaurants : new java.util.concurrent.CopyOnWriteArrayList<>();
        if (shouldUseDatabase() || !restaurants.isEmpty()) return;
        synchronized (restaurants) {
            if (shouldUseDatabase() || !restaurants.isEmpty()) return;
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

    private boolean shouldUseDatabase() {
        return shared ? DatabaseConnection.isConfigured() : DatabaseConnection.hasCustomConnectionSupplier();
    }
    public List<Restaurant> getAllRestaurants() {
        return restaurants;
    }

    public void syncFromDatabase() {
        if (!shouldUseDatabase()) return;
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
        if (shouldUseDatabase()) {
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
        synchronized (restaurants) {
            boolean replaced = false;
            for (int i = 0; i < restaurants.size(); i++) {
                if (restaurants.get(i).getId() == id) {
                    saved.getMenu().clear();
                    for (MenuItem item : restaurants.get(i).getMenu()) saved.addMenuItem(copyItem(item));
                    restaurants.set(i, saved);
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                restaurants.add(saved);
            }
        }

    }

    public MenuItem createMenuItem(int restaurantId, MenuItem item) {
        return persistMenuItem(restaurantId, item, true);
    }

    public void saveMenuItem(int restaurantId, MenuItem item) {
        if (item != null) persistMenuItem(restaurantId, item, false);
    }

    private MenuItem persistMenuItem(int restaurantId, MenuItem draft, boolean creation) {
        if (restaurantId <= 0) throw new IllegalArgumentException("Restaurant ID must be positive.");
        validateItem(draft, creation);
        synchronized (restaurants) {
            Restaurant parent = findById(restaurantId);
            MenuItem saved = copyItem(draft);
            if (shouldUseDatabase()) {
                try (Connection conn = DatabaseConnection.getConnection()) {
                    conn.setAutoCommit(false);
                    try {
                        if (creation) {
                            try (PreparedStatement lock = conn.prepareStatement("SELECT pg_advisory_xact_lock(731042, 1)")) {
                                lock.executeQuery().close();
                            }
                            if (saved.getId() == 0) saved = new MenuItem(allocateMenuItemId(conn),
                                    saved.getName(), saved.getPrice(), saved.isAvailable());
                        }
                        writeMenuItem(conn, restaurantId, saved, creation);
                        conn.commit();
                    } catch (SQLException | RuntimeException failure) {
                        try { conn.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                        throw failure;
                    }
                } catch (SQLException failure) {
                    if ("2200H".equals(failure.getSQLState()))
                        throw new IllegalStateException("Catalogue ID space exhausted.", failure);
                    throw new IllegalStateException("Failed to persist restaurant catalogue.", failure);
                }
            } else {
                if (parent == null) throw new IllegalArgumentException("Restaurant not found.");
                if (creation) {
                    if (saved.getId() == 0) {
                        long maximum = restaurants.stream().flatMap(r -> r.getMenu().stream())
                                .mapToLong(MenuItem::getId).max().orElse(0);
                        if (maximum >= Integer.MAX_VALUE) throw new IllegalStateException("Catalogue ID space exhausted.");
                        saved = new MenuItem((int) (maximum + 1), saved.getName(), saved.getPrice(), saved.isAvailable());
                    }
                    if (itemOwner(saved.getId()) != null) throw new IllegalArgumentException("Menu item ID already exists.");
                } else if (itemOwner(saved.getId()) != parent) {
                    throw new IllegalArgumentException("Menu item not found in this restaurant.");
                }
            }
            if (parent != null) {
                for (int i = 0; i < parent.getMenu().size(); i++) {
                    if (parent.getMenu().get(i).getId() == saved.getId()) {
                        parent.getMenu().set(i, saved);
                        return copyItem(saved);
                    }
                }
                parent.addMenuItem(saved);
            }
            return copyItem(saved);
        }
    }

    private static void validateItem(MenuItem item, boolean creation) {
        if (item == null) throw new IllegalArgumentException("Select a menu item first.");
        if (item.getId() < 0 || (!creation && item.getId() == 0))
            throw new IllegalArgumentException("Menu item ID must be positive.");
        if (item.getName() == null || item.getName().isBlank())
            throw new IllegalArgumentException("Menu item name must not be blank.");
        if (!Double.isFinite(item.getPrice()) || item.getPrice() <= 0)
            throw new IllegalArgumentException("Menu item price must be a positive finite number.");
    }

    private static MenuItem copyItem(MenuItem item) {
        return new MenuItem(item.getId(), item.getName(), item.getPrice(), item.isAvailable());
    }

    private Restaurant itemOwner(int id) {
        for (Restaurant parent : restaurants)
            for (MenuItem item : parent.getMenu()) if (item.getId() == id) return parent;
        return null;
    }

    private static int allocateMenuItemId(Connection conn) throws SQLException {
        for (int attempt = 0; attempt < 1024; attempt++) {
            long id;
            try (PreparedStatement next = conn.prepareStatement(
                    "SELECT nextval(pg_get_serial_sequence('menu_items', 'item_id'))");
                 ResultSet row = next.executeQuery()) {
                if (!row.next()) throw new SQLException("Catalogue sequence returned no value.");
                id = row.getLong(1);
                if (row.wasNull()) throw new SQLException("Catalogue sequence migration is required.");
            }
            if (id <= 0 || id > Integer.MAX_VALUE) throw new IllegalStateException("Catalogue ID space exhausted.");
            try (PreparedStatement exists = conn.prepareStatement("SELECT 1 FROM menu_items WHERE item_id = ?")) {
                exists.setInt(1, (int) id);
                try (ResultSet row = exists.executeQuery()) { if (!row.next()) return (int) id; }
            }
        }
        throw new IllegalStateException("Catalogue sequence overlaps existing IDs; maintenance is required.");
    }

    private static void writeMenuItem(Connection conn, int restaurantId, MenuItem item, boolean creation) throws SQLException {
        String sql = creation
                ? "INSERT INTO menu_items (item_id, restaurant_id, name, price, is_available) VALUES (?, ?, ?, ?, ?)"
                : "UPDATE menu_items SET name = ?, price = ?, is_available = ? WHERE item_id = ? AND restaurant_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            if (creation) {
                stmt.setInt(1, item.getId()); stmt.setInt(2, restaurantId);
                stmt.setString(3, item.getName()); stmt.setDouble(4, item.getPrice()); stmt.setBoolean(5, item.isAvailable());
            } else {
                stmt.setString(1, item.getName()); stmt.setDouble(2, item.getPrice()); stmt.setBoolean(3, item.isAvailable());
                stmt.setInt(4, item.getId()); stmt.setInt(5, restaurantId);
            }
            int affected = stmt.executeUpdate();
            if (!creation && affected == 0) throw new IllegalArgumentException("Menu item not found in this restaurant.");
            if (affected != 1) throw new SQLException("Menu item write did not affect exactly one record.");
        }
    }
}
