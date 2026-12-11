package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.sql.Types;

public class RestaurantRepository {

    private static final Logger LOGGER = Logger.getLogger(RestaurantRepository.class.getName());
    private static final List<Restaurant> SHARED_RESTAURANTS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<Restaurant> restaurants;
    private final boolean shared;

    public RestaurantRepository() { this(true); }


    public RestaurantRepository(boolean useShared) {
        shared = useShared;
        restaurants = useShared ? SHARED_RESTAURANTS : new java.util.concurrent.CopyOnWriteArrayList<>();
        if (shouldUseDatabase() || !restaurants.isEmpty()) return;
        synchronized (restaurants) {
            if (shouldUseDatabase() || !restaurants.isEmpty()) return;
            Restaurant r1 = new Restaurant(1, "Burger King", true, 32.2211, 35.2544);
            r1.setCategory("Fast Food");
            r1.addMenuItem(new MenuItem(1, "Burger", 20.0, true));
            r1.addMenuItem(new MenuItem(2, "Fries", 10.0, false));

            Restaurant r2 = new Restaurant(2, "Pizza Time", false, 32.2250, 35.2420);
            r2.setCategory("Pizza");
            r2.addMenuItem(new MenuItem(3, "Margarita", 30.0, true));

            restaurants.add(r1);
            restaurants.add(r2);
        }
    }

    public static synchronized void clearOnClose() {
        synchronized (SHARED_RESTAURANTS) { SHARED_RESTAURANTS.clear(); }
    }

    public static RestaurantRepository createIsolated() {return new RestaurantRepository(false);}

    public static synchronized void resetSharedStorage() {
        synchronized (SHARED_RESTAURANTS) {
            SHARED_RESTAURANTS.clear();
            seedDefaultRestaurants(SHARED_RESTAURANTS);
        }
    }

    private static void seedDefaultRestaurants(List<Restaurant> target) {
        Restaurant r1 = new Restaurant(1, "Burger King", true, "Fast Food", 32.2211, 35.2544);
        r1.addMenuItem(new MenuItem(1, "Burger", 20.0, true));
        r1.addMenuItem(new MenuItem(2, "Fries", 10.0, false));

        Restaurant r2 = new Restaurant(2, "Pizza Time", false, "Pizza", 32.2250, 35.2420);
        r2.addMenuItem(new MenuItem(3, "Margarita", 30.0, true));

        target.add(r1);
        target.add(r2);
    }

    private boolean shouldUseDatabase() {
        return shared ? DatabaseConnection.isConfigured() : DatabaseConnection.hasCustomConnectionSupplier();
    }
    public List<Restaurant> getAllRestaurants() {
        return restaurants;
    }
    public List<Restaurant> snapshotRestaurants() {
        synchronized (restaurants) {
            return restaurants.stream().map(Restaurant::copy).toList();
        }
    }

    public void syncFromDatabase() {
        if (!shouldUseDatabase()) {
            return;
        }

        String sql = "SELECT r.restaurant_id, r.name AS r_name, r.is_open, r.category, r.*, " +
                "m.item_id, m.name AS m_name, m.price, m.is_available " +
                "FROM restaurants r " +
                "LEFT JOIN menu_items m ON r.restaurant_id = m.restaurant_id " +
                "ORDER BY r.restaurant_id, m.item_id";

        synchronized (restaurants) {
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

                        try {
                            double lat = rs.getDouble("latitude");
                            if (!rs.wasNull() && Double.isFinite(lat) && lat >= -90.0 && lat <= 90.0) {
                                restaurant.setLatitude(lat);
                            }
                        } catch (SQLException ignored) {
                        }
                        try {
                            double lon = rs.getDouble("longitude");
                            if (!rs.wasNull() && Double.isFinite(lon) && lon >= -180.0 && lon <= 180.0) {
                                restaurant.setLongitude(lon);
                            }
                        } catch (SQLException ignored) {
                        }
                        loadedMap.put(rId, restaurant);
                    }

                    int itemId = rs.getInt("item_id");
                    if (!rs.wasNull() && itemId > 0) {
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
                throw new IllegalStateException("Failed to sync restaurants from database: " + e.getMessage(), e);
            }
        }
    }

    public Restaurant findById(int restaurantId) {
        synchronized (restaurants) {
            for (Restaurant r : restaurants) {
                if (r != null && r.getId() == restaurantId) {
                    return r;
                }
            }
        }
        return null;
    }

    public void saveRestaurant(Restaurant draft) {
        if (draft == null) return;
        Restaurant saved = validatedRestaurant(draft, false);
        synchronized (restaurants) {
            Restaurant current = findById(saved.getId());
            if (shouldUseDatabase()) {
                transaction(conn -> writeRestaurant(conn, saved, false));
            } else if (current == null) {
                throw new IllegalArgumentException("Restaurant not found.");
            }
            saved.getMenu().clear();
            if (current != null) for (MenuItem item : current.getMenu()) saved.addMenuItem(copyItem(item));
            if (current != null) restaurants.set(restaurants.indexOf(current), saved);
            else restaurants.add(saved);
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

    public Restaurant createRestaurant(Restaurant draft) {
        Restaurant saved = validatedRestaurant(draft, true);
        synchronized (restaurants) {
            if (shouldUseDatabase()) {
                transaction(conn -> {
                    lockCreation(conn);
                    if (saved.getId() == 0) saved.setId(allocateDatabaseId(conn, true));
                    writeRestaurant(conn, saved, true);
                    for (MenuItem item : saved.getMenu()) writeMenuItem(conn, saved.getId(), item, true);
                });
            } else {
                if (saved.getId() == 0) saved.setId(nextMemoryId(true));
                if (findById(saved.getId()) != null) throw new IllegalArgumentException("Restaurant ID already exists.");
                for (MenuItem item : saved.getMenu()) {
                    if (itemOwner(item.getId()) != null) throw new IllegalArgumentException("Menu item ID already exists.");
                }
            }
            Restaurant cached = findById(saved.getId());
            if (cached == null) restaurants.add(saved);
            else restaurants.set(restaurants.indexOf(cached), saved);
            return saved.copy();
        }
    }

    private static Restaurant validatedRestaurant(Restaurant draft, boolean creation) {
        if (draft == null) throw new IllegalArgumentException("Select a restaurant first.");
        if (draft.getId() < 0 || (!creation && draft.getId() == 0))
            throw new IllegalArgumentException("Restaurant ID must be positive.");
        if (draft.getName() == null || draft.getName().isBlank())
            throw new IllegalArgumentException("Restaurant name must not be blank.");
        Restaurant saved = new Restaurant(draft.getId(), draft.getName(), draft.isOpen(), draft.getCategory(),
                draft.getLatitude(), draft.getLongitude());
        if (creation) {
            java.util.Set<Integer> ids = new java.util.HashSet<>();
            for (MenuItem item : draft.getMenu()) {
                validateItem(item, false);
                if (!ids.add(item.getId())) throw new IllegalArgumentException("Menu item ID already exists.");
                saved.addMenuItem(copyItem(item));
            }
        }
        return saved;
    }

    private int nextMemoryId(boolean restaurant) {
        long max = 0;
        for (Restaurant parent : restaurants) {
            if (restaurant) max = Math.max(max, parent.getId());
            else for (MenuItem item : parent.getMenu()) max = Math.max(max, item.getId());
        }
        if (max >= Integer.MAX_VALUE) throw new IllegalStateException("Catalogue ID space exhausted.");
        return (int) (max + 1);
    }

    private static void lockCreation(Connection conn) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT pg_advisory_xact_lock(731042, 1)")) {
            stmt.executeQuery().close();
        }
    }


    private static int allocateDatabaseId(Connection conn, boolean isRestaurant) throws SQLException {
        String sequenceQuery = isRestaurant
                ? "SELECT nextval(pg_get_serial_sequence('restaurants', 'restaurant_id'))"
                : "SELECT nextval(pg_get_serial_sequence('menu_items', 'item_id'))";
        String existenceQuery = isRestaurant
                ? "SELECT 1 FROM restaurants WHERE restaurant_id = ?"
                : "SELECT 1 FROM menu_items WHERE item_id = ?";
        for (int attempt = 0; attempt < 1024; attempt++) {  long id;
            try (PreparedStatement stmt = conn.prepareStatement(sequenceQuery);
                 ResultSet rs = stmt.executeQuery()) {
                if (!rs.next())
                    throw new SQLException("Catalogue sequence returned no value.");
                id = rs.getLong(1);
                if (rs.wasNull())
                    throw new SQLException("Catalogue sequence migration is required."); }
            if (id <= 0 || id > Integer.MAX_VALUE)
                throw new IllegalStateException("Catalogue ID space exhausted.");
            try (PreparedStatement stmt = conn.prepareStatement(existenceQuery)) {
                stmt.setInt(1, (int) id);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (!rs.next())  return (int) id;
                } } }
        throw new IllegalStateException("Catalogue sequence overlaps existing IDs; maintenance is required.");
    }


    @FunctionalInterface private interface Write { void run(Connection conn) throws SQLException; }

    private static void transaction(Write write) {
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                write.run(conn);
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
    }

    private static void writeRestaurant(Connection conn, Restaurant saved, boolean creation) throws SQLException {
        String sql = creation
                ? "INSERT INTO restaurants (restaurant_id, name, is_open, category, latitude, longitude) VALUES (?, ?, ?, ?, ?, ?)"
                : "UPDATE restaurants SET name = ?, is_open = ?, category = ?, latitude = ?, longitude = ? WHERE restaurant_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            int start = creation ? 2 : 1;
            if (creation) stmt.setInt(1, saved.getId());
            stmt.setString(start, saved.getName());
            stmt.setBoolean(start + 1, saved.isOpen());
            stmt.setString(start + 2, saved.getCategory());
            if (saved.getLatitude() == null) stmt.setNull(start + 3, Types.DOUBLE);
            else stmt.setDouble(start + 3, saved.getLatitude());
            if (saved.getLongitude() == null) stmt.setNull(start + 4, Types.DOUBLE);
            else stmt.setDouble(start + 4, saved.getLongitude());
            if (!creation) stmt.setInt(6, saved.getId());
            int affected = stmt.executeUpdate();
            if (!creation && affected == 0) throw new IllegalArgumentException("Restaurant not found.");
            if (affected != 1) throw new SQLException("Restaurant write did not affect exactly one record.");
        }
    }
}
