package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.BicycleDriver;
import org.example.fooddelivery.domain.CarDriver;
import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.ElectricVehicleDriver;
import org.example.fooddelivery.domain.ExpressOrder;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.MotorcycleDriver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderItem;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.ScheduledOrder;
import org.example.fooddelivery.domain.StandardOrder;
import org.example.fooddelivery.domain.User;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.example.fooddelivery.service.observer.DurableOrderObserver;
import java.util.logging.Level;
import java.util.logging.Logger;

public class OrderRepository implements OrderStorage {
    private static final Logger LOGGER = Logger.getLogger(OrderRepository.class.getName());
    private static final Comparator<Order> NEWEST_FIRST = Comparator
            .comparing(Order::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Comparator.comparingInt(Order::getOrderID).reversed());
    private static final List<Order> sharedOrders = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<Order> orderList;
    private final boolean shared;
    private final NotificationOutbox notificationOutbox;
    private final NotificationRepository notifications;
    private final CopyOnWriteArrayList<DurableOrderObserver> notificationObservers = new CopyOnWriteArrayList<>();
    private static long sharedNextId = 1;
    private long nextId = 1;

    public OrderRepository() { this(true); }

    public OrderRepository(boolean useShared) {
        this(useShared, useShared ? NotificationOutbox.shared() : NotificationOutbox.isolated());
    }

    public OrderRepository(boolean useShared, NotificationOutbox notificationOutbox) {
        this.notificationOutbox = java.util.Objects.requireNonNull(notificationOutbox);
        this.notifications = useShared ? NotificationRepository.shared() : new NotificationRepository(true);
        this.shared = useShared;
        orderList = useShared ? sharedOrders : new java.util.concurrent.CopyOnWriteArrayList<>();
        if (DatabaseConnection.isConfigured() || !orderList.isEmpty()) return;
        synchronized (orderList) {
            if (DatabaseConnection.isConfigured() || !orderList.isEmpty()) return;
            List<OrderItem> orderItemList = new ArrayList<>();
            MenuItem menuItem = new MenuItem(1, "Burger", 20.0, true);

            orderItemList.add(new OrderItem(menuItem, 3));
            User customer = new User("Nbogh", "124124.g", Role.Customer);
            Restaurant restaurant = new Restaurant(1, "Burger King", true, 32.2211, 35.2544);
            restaurant.addMenuItem(menuItem);
            Order order = Order.restoreFromDatabase(1, customer, restaurant, orderItemList, 60.0, 5.0, "Nablus",
                    null, 60.0, false, OrderStatus.PENDING);
            orderList.add(order);
        }
    }

    public static synchronized void clearOnClose() {
        synchronized (sharedOrders) {
            sharedOrders.clear();
            sharedNextId = 1;
            NotificationOutbox.shared().clearMemory();
        }
    }

    public NotificationRepository notifications() { return notifications; }

    public void addNotificationObserver(DurableOrderObserver observer) {
        notificationObservers.addIfAbsent(java.util.Objects.requireNonNull(observer));
    }

    boolean shouldUseDatabase() {
        return shared ? DatabaseConnection.isConfigured() : DatabaseConnection.hasCustomConnectionSupplier();
    }

    @Override
    public int allocateOrderId() {
        if (shouldUseDatabase()) {
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement next = conn.prepareStatement(
                         "SELECT nextval(pg_get_serial_sequence('orders', 'order_id'))");
                 PreparedStatement exists = conn.prepareStatement(
                         "SELECT 1 FROM orders WHERE order_id = ?")) {
                while (true) {
                    long id;
                    try (ResultSet rs = next.executeQuery()) {
                        if (!rs.next()) throw new SQLException("Order sequence returned no ID");
                        id = rs.getLong(1);
                    }

                    if (id <= 0 || id > Integer.MAX_VALUE) {
                        throw new IllegalStateException("Positive int order IDs exhausted");
                    }

                    exists.setInt(1, (int) id);
                    try (ResultSet rs = exists.executeQuery()) {
                        if (!rs.next()) return (int) id;
                    }
                }
            } catch (SQLException ex) {
                throw new IllegalStateException(
                        "Failed to allocate order ID (sequence may be exhausted)", ex);
            }
        }

        synchronized (orderList) {
            long candidate = shared ? sharedNextId : nextId;
            for (Order order : orderList) {
                candidate = Math.max(candidate, (long) order.getOrderID() + 1);
            }

            if (candidate > Integer.MAX_VALUE) {
                throw new IllegalStateException("Positive int order IDs exhausted");
            }

            if (shared) sharedNextId = candidate + 1;
            else nextId = candidate + 1;

            return (int) candidate;
        }
    }

    public List<Order> getAllOrders() {
        List<Order> result = new ArrayList<>(orderList);
        result.sort(NEWEST_FIRST);
        return result;
    }

    public List<Order> findOrdersByCustomer(String username) {
        List<Order> customerOrders = new ArrayList<>();
        if (username == null || username.isBlank()) {
            customerOrders.sort(NEWEST_FIRST);
            return customerOrders;
        }

        if (!shouldUseDatabase()) {
            for (Order o : orderList) {
                if (o.getCustomer() != null && username.equalsIgnoreCase(o.getCustomer().getUsername()))
                    customerOrders.add(o);
            }
            customerOrders.sort(NEWEST_FIRST);
            return customerOrders;
        }

        String sql = "SELECT o.order_id, o.order_type, o.scheduled_delivery_time, o.total_price, o.final_price, " +
                "o.delivery_distance, o.delivery_address, o.order_status, o.is_paid, o.created_at, o.driver_id, " +
                "r.restaurant_id, r.name AS r_name, r.is_open, r.category, r.*, " +
                "d.driver_name, d.is_available AS d_avail, d.distance AS d_dist, d.eta_minutes AS d_eta, " +
                "d.driver_type, d.max_delivery_distance_km, d.max_order_items, d.battery_percentage, d.max_range_km " +
                "FROM orders o " +
                "LEFT JOIN restaurants r ON o.restaurant_id = r.restaurant_id " +
                "LEFT JOIN drivers d ON o.driver_id = d.driver_id " +
                "WHERE LOWER(o.customer_username) = LOWER(?) " +
                "ORDER BY o.created_at DESC NULLS LAST, o.order_id DESC";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, username.trim());
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    int orderId = rs.getInt("order_id");
                    Restaurant restaurant = extractRestaurantFromRow(rs);

                    List<OrderItem> items = loadOrderItems(conn, orderId);
                    User user = new User(username, "", Role.Customer);

                    customerOrders.add(instantiateOrderFromRow(rs, orderId, user, restaurant, items));
                }
                customerOrders.sort(NEWEST_FIRST);
                return customerOrders;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load the customer's orders.", e);
        }

    }

    private Order instantiateOrderFromRow(ResultSet rs, int orderId, User user, Restaurant restaurant, List<OrderItem> items)
            throws SQLException {
        double totalPrice = rs.getDouble("total_price");
        double distance = rs.getDouble("delivery_distance");
        String address = rs.getString("delivery_address");
        String orderType = rs.getString("order_type");
        Timestamp schedTs = rs.getTimestamp("scheduled_delivery_time");
        LocalDateTime createdAt = rs.getObject("created_at", LocalDateTime.class);

        Driver driver = extractDriverFromRow(rs);
        double finalPrice = rs.getDouble("final_price");
        boolean paid = rs.getBoolean("is_paid");
        String statusStr = rs.getString("order_status");
        OrderStatus status = statusStr == null ? OrderStatus.PENDING : OrderStatus.valueOf(statusStr);
        if ("EXPRESS".equalsIgnoreCase(orderType)) {
            return ExpressOrder.restoreFromDatabase(orderId, user, restaurant, items, totalPrice,
                    distance, address, driver, finalPrice, paid, status, createdAt);
        } else if ("SCHEDULED".equalsIgnoreCase(orderType)) {
            if (schedTs == null) throw new SQLException("Scheduled delivery time cannot be null");
            return ScheduledOrder.restoreFromDatabase(orderId, user, restaurant, items, totalPrice,
                    distance, address, schedTs.toLocalDateTime(), driver, finalPrice, paid, status, createdAt);
        }
        return StandardOrder.restoreFromDatabase(orderId, user, restaurant, items, totalPrice,
                distance, address, driver, finalPrice, paid, status, createdAt);
    }

    private Driver extractDriverFromRow(ResultSet rs) throws SQLException {
        int driverId = rs.getInt("driver_id");
        if (!rs.wasNull() && driverId > 0) {
            String dName = rs.getString("driver_name") != null
                    ? rs.getString("driver_name") : ("Driver #" + driverId);
            boolean dAvail = rs.getBoolean("d_avail");
            double dDist = rs.getDouble("d_dist");
            if (rs.wasNull()) throw new SQLException("Driver distance must not be null");
            double dEta = rs.getDouble("d_eta");
            if (rs.wasNull()) throw new SQLException("Driver ETA must not be null");
            String dType = rs.getString("driver_type");
            double maxDVal = rs.getDouble("max_delivery_distance_km");
            Double maxD = rs.wasNull() ? null : maxDVal;
            int maxIVal = rs.getInt("max_order_items");
            Integer maxI = rs.wasNull() ? null : maxIVal;
            double batVal = rs.getDouble("battery_percentage");
            Double bat = rs.wasNull() ? null : batVal;
            double rngVal = rs.getDouble("max_range_km");
            Double rng = rs.wasNull() ? null : rngVal;
            return DriverRepository.mapRowToDriver(
                    driverId, dName, dAvail, dDist, dEta, dType, maxD, maxI, bat, rng);
        }
        return null;
    }

    private List<OrderItem> loadOrderItems(Connection conn, int orderId) throws SQLException {
        List<OrderItem> items = new ArrayList<>();
        String sql = "SELECT item_id, COALESCE(item_name, 'Item') AS name, COALESCE(item_price, 0.0) AS price, quantity " +
                "FROM order_items WHERE order_id = ?";
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, orderId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    MenuItem menuItem = new MenuItem(
                            rs.getInt("item_id"),
                            rs.getString("name"),
                            rs.getDouble("price"),
                            true
                    );
                    items.add(new OrderItem(menuItem, rs.getInt("quantity")));
                }
            }
        }
        return items;
    }

    @Override
    public void insertOrder(Order order) {
        if (order == null || order.getOrderID() <= 0) {
            throw new IllegalArgumentException("New order ID must be positive.");
        }
        synchronized (orderList) {
            if (findById(order.getOrderID()) != null) {
                throw new IllegalStateException("Duplicate new order ID: " + order.getOrderID());
            }
            NotificationOutbox.Batch intents = notificationOutbox.prepare(order, notificationObservers);
            boolean database = shouldUseDatabase();
            if (database) saveOrderToDatabase(order, true, intents);
            orderList.add(order);
            if (!database) notificationOutbox.committedInMemory(intents);
        }
    }

    public static void resetSharedStorage() {
        synchronized (sharedOrders) {
            sharedOrders.clear();
            sharedNextId = 1;
            NotificationOutbox.shared().clearMemory();
            NotificationRepository.resetSharedStorage();
        }
    }

    @Override
    public void saveOrder(Order order) {
        if (order == null) return;

        NotificationOutbox.Batch intents = notificationOutbox.prepare(order, notificationObservers);
        boolean database = shouldUseDatabase();
        if (database) saveOrderToDatabase(order, false, intents);
        synchronized (orderList) {
            Order previous = !database && order.getOrderStatus() == OrderStatus.DELIVERED
                    ? findById(order.getOrderID()) : null;
            boolean delivered = previous != null && previous.getOrderStatus() == OrderStatus.OUT_FOR_DELIVERY;
            cacheOrderInMemory(order);
            if (delivered) notificationOutbox.enqueueDeliveryEmailInMemory(intents);
        }
        if (!database) notificationOutbox.committedInMemory(intents);
    }

    private void cacheOrderInMemory(Order order) {
        synchronized (orderList) {
            for (Order existing : orderList) {
                if (existing.getOrderID() == order.getOrderID()) {
                    if (existing != order && existing.getOrderStatus() != OrderStatus.CANCELLED
                            && existing.getOrderStatus() != OrderStatus.DELIVERED) {
                        existing.applyStateFrom(order);
                    }
                    return;
                }
            }
            orderList.add(order);
        }
    }

    public boolean isTransactionalWith(DriverRepository drivers) {
        return shouldUseDatabase() && drivers != null && drivers.shouldUseDatabase()
                && getClass() == OrderRepository.class && drivers.getClass() == DriverRepository.class;
    }

    public void assignDriverAtomically(Order updated, Driver driver, DriverRepository drivers) {
        updated.validateStatusTransition(updated.getOrderStatus());
        if (updated.getDriver() == null || updated.getDriver().getDriverID() != driver.getDriverID()) {
            throw new IllegalArgumentException("Order and driver assignment must match.");
        }
        NotificationOutbox.Batch intents = notificationOutbox.prepare(updated, notificationObservers);
        synchronized (DriverRepository.class) {
            try (Connection conn = DatabaseConnection.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    if (drivers.executeDriverUpsertOnConnection(conn, driver, true) != 1)
                        throw new IllegalStateException("No eligible drivers available: selected driver was concurrently reserved.");
                    try (PreparedStatement stmt = conn.prepareStatement(
                            "UPDATE orders SET driver_id = ? WHERE order_id = ? AND driver_id IS NULL "
                                    + "AND order_status NOT IN ('DELIVERED', 'CANCELLED')")) {
                        stmt.setInt(1, driver.getDriverID());
                        stmt.setInt(2, updated.getOrderID());
                        if (stmt.executeUpdate() != 1)
                            throw new IllegalStateException("Order is no longer eligible for driver assignment.");
                    }
                    notificationOutbox.enqueue(conn, intents);
                    conn.commit();
                } catch (SQLException | RuntimeException failure) {
                    try { conn.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                    throw failure;
                }
            } catch (SQLException failure) {
                throw new IllegalStateException("Could not persist driver assignment.", failure);
            }
            drivers.cacheDriverInMemory(driver);
            Order cached = findById(updated.getOrderID());
            if (cached != null && cached.getOrderStatus() != OrderStatus.DELIVERED
                    && cached.getOrderStatus() != OrderStatus.CANCELLED) cached.setDriver(driver);
        }
    }

    private void saveOrderToDatabase(Order order, boolean insertOnly, NotificationOutbox.Batch intents) {
        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (!insertOnly) notificationOutbox.enqueueDeliveryEmail(conn, intents);
                executeOrderOnConnection(conn, order, insertOnly);
                notificationOutbox.enqueue(conn, intents);
                conn.commit();
            } catch (SQLException | RuntimeException failure) {
                try { conn.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Could not save the order. No changes were committed.", failure);
        }
    }

    public void releaseDriverAtomically(Order order, Driver driver, DriverRepository drivers) {
        if (!isTransactionalWith(drivers) || driver == null || !driver.isAvailable()
                || order.getDriver() == null || order.getDriver().getDriverID() != driver.getDriverID()
                || (order.getOrderStatus() != OrderStatus.DELIVERED && order.getOrderStatus() != OrderStatus.CANCELLED)) {
            throw new IllegalArgumentException("A terminal order and its released driver must match.");
        }
        NotificationOutbox.Batch intents = notificationOutbox.prepare(order, notificationObservers);
        synchronized (DriverRepository.class) {
            try (Connection conn = DatabaseConnection.getConnection()) {
                conn.setAutoCommit(false);
                try {
                    if (drivers.executeDriverUpsertOnConnection(conn, driver, false) != 1)
                        throw new SQLException("Driver release did not update one row.");
                    notificationOutbox.enqueueDeliveryEmail(conn, intents);
                    executeOrderOnConnection(conn, order, false);
                    notificationOutbox.enqueue(conn, intents);
                    conn.commit();
                } catch (SQLException | RuntimeException failure) {
                    try { conn.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                    throw failure;
                }
            } catch (SQLException failure) {
                throw new IllegalStateException("Could not persist driver release.", failure);
            }
            drivers.cacheDriverInMemory(driver);
            cacheOrderInMemory(order);
        }
    }

    private void executeOrderOnConnection(Connection conn, Order order, boolean insertOnly) throws SQLException {
        String orderType = "STANDARD";
        Timestamp scheduledTime = null;
        if (order instanceof ExpressOrder) {
            orderType = "EXPRESS";
        } else if (order instanceof ScheduledOrder scheduledOrder && scheduledOrder.getScheduledDeliveryTime() != null) {
            orderType = "SCHEDULED";
            scheduledTime = Timestamp.valueOf(scheduledOrder.getScheduledDeliveryTime());
        }

        String upsertOrderSql = "INSERT INTO orders (order_id, customer_username, restaurant_id, driver_id, order_type, " +
                "total_price, final_price, delivery_distance, delivery_address, order_status, is_paid, scheduled_delivery_time, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                (insertOnly ? "" : "ON CONFLICT (order_id) DO UPDATE SET " +
                "order_type = EXCLUDED.order_type, " +
                "scheduled_delivery_time = EXCLUDED.scheduled_delivery_time, " +
                "driver_id = EXCLUDED.driver_id, final_price = EXCLUDED.final_price, " +
                "order_status = EXCLUDED.order_status, is_paid = EXCLUDED.is_paid");

        try (PreparedStatement stmt = conn.prepareStatement(upsertOrderSql)) {
            stmt.setInt(1, order.getOrderID());
            stmt.setString(2, order.getCustomer() != null ? order.getCustomer().getUsername() : null);
            if (order.getRestaurant() != null) {
                stmt.setInt(3, order.getRestaurant().getId());
            } else {
                stmt.setNull(3, Types.INTEGER);
            }
            if (order.getDriver() != null) {
                stmt.setInt(4, order.getDriver().getDriverID());
            } else {
                stmt.setNull(4, Types.INTEGER);
            }
            stmt.setString(5, orderType);
            stmt.setDouble(6, order.getTotalPrice());
            stmt.setDouble(7, order.getFinalPrice());
            stmt.setDouble(8, order.getDeliveryDistance());
            stmt.setString(9, order.getDeliveryAddress());
            stmt.setString(10, order.getOrderStatus() != null ? order.getOrderStatus().name() : OrderStatus.PENDING.name());
            stmt.setBoolean(11, order.isPaid());
            if (scheduledTime != null) {
                stmt.setTimestamp(12, scheduledTime);
            } else {
                stmt.setNull(12, Types.TIMESTAMP);
            }
            if (order.getCreatedAt() == null) stmt.setNull(13, Types.TIMESTAMP);
            else stmt.setObject(13, order.getCreatedAt(), Types.TIMESTAMP);
            int written = stmt.executeUpdate();
            if (written != 1) {
                throw new SQLException(insertOnly
                        ? "Order insertion did not create one row."
                        : "Order save did not affect exactly one row.");
            }
        }

        if (order.getOrderItemList() != null && !order.getOrderItemList().isEmpty()) {
            if (!insertOnly) {
                try (PreparedStatement delStmt = conn.prepareStatement("DELETE FROM order_items WHERE order_id = ?")) {
                    delStmt.setInt(1, order.getOrderID());
                    delStmt.executeUpdate();
                }
            }

            String insertItemSql = "INSERT INTO order_items (order_id, item_id, item_name, item_price, quantity) VALUES (?, ?, ?, ?, ?)";
            try (PreparedStatement itemStmt = conn.prepareStatement(insertItemSql)) {
                for (OrderItem item : order.getOrderItemList()) {
                    if (item.getMenuItem() != null) {
                        itemStmt.setInt(1, order.getOrderID());
                        itemStmt.setInt(2, item.getMenuItem().getId());
                        itemStmt.setString(3, item.getMenuItem().getName());
                        itemStmt.setDouble(4, item.getMenuItem().getPrice());
                        itemStmt.setInt(5, item.getQuantity());
                        itemStmt.addBatch();
                    }
                }
                itemStmt.executeBatch();
            }
        }
    }

    @Override
    public Order findById(int orderID) {
        for (Order order : orderList) {
            if (order.getOrderID() == orderID) {
                return order;
            }
        }
        return null;
    }

    public void syncFromDatabase() {
        if (!shouldUseDatabase()) return;
        String sql = "SELECT o.order_id, o.customer_username, o.restaurant_id, o.driver_id, o.order_type, " +
                "o.total_price, o.final_price, o.delivery_distance, o.delivery_address, " +
                "o.order_status, o.is_paid, o.scheduled_delivery_time, o.created_at, " +
                "r.name AS r_name, r.is_open, r.category, r.*, " +
                "u.full_name, u.phone, " +
                "d.driver_name, d.is_available AS d_avail, d.distance AS d_dist, d.eta_minutes AS d_eta, " +
                "d.driver_type, d.max_delivery_distance_km, d.max_order_items, d.battery_percentage, d.max_range_km " +
                "FROM orders o " +
                "LEFT JOIN restaurants r ON o.restaurant_id = r.restaurant_id " +
                "LEFT JOIN users u ON LOWER(o.customer_username) = LOWER(u.username) " +
                "LEFT JOIN drivers d ON o.driver_id = d.driver_id " +
                "ORDER BY o.created_at DESC NULLS LAST, o.order_id DESC";

        List<Order> loaded = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                int orderId = rs.getInt("order_id");
                String username = rs.getString("customer_username");
                User user = new User(username != null ? username : "Customer", "", Role.Customer);
                user.setFullName(rs.getString("full_name"));
                user.setPhone(rs.getString("phone"));

                Restaurant restaurant = extractRestaurantFromRow(rs);

                List<OrderItem> items = loadOrderItems(conn, orderId);
                loaded.add(instantiateOrderFromRow(rs, orderId, user, restaurant, items));
            }

            orderList.clear();
            orderList.addAll(loaded);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load orders from the database.", e);
        }
    }
    public static OrderRepository createIsolated() {
        return new OrderRepository(false);
    }
    private Restaurant extractRestaurantFromRow(ResultSet rs) throws SQLException {
        Restaurant restaurant = new Restaurant(
                rs.getInt("restaurant_id"),
                rs.getString("r_name") != null ? rs.getString("r_name") : "Restaurant",
                rs.getBoolean("is_open")
        );
        restaurant.setCategory(rs.getString("category") != null ? rs.getString("category") : "Fast Food");
        Double rLat = readOptionalDouble(rs, "r_lat", "latitude");
        if (rLat != null && Double.isFinite(rLat) && rLat >= -90.0 && rLat <= 90.0) {
            restaurant.setLatitude(rLat);
        }
        Double rLon = readOptionalDouble(rs, "r_lon", "longitude");
        if (rLon != null && Double.isFinite(rLon) && rLon >= -180.0 && rLon <= 180.0) {
            restaurant.setLongitude(rLon);
        }
        return restaurant;
    }
    private static Double readOptionalDouble(ResultSet rs, String primaryCol, String fallbackCol) {
        try {
            double val = rs.getDouble(primaryCol);
            if (!rs.wasNull()) {
                return val;
            }
        } catch (SQLException ignored) {
        }
        try {
            double val = rs.getDouble(fallbackCol);
            if (!rs.wasNull()) {
                return val;
            }
        } catch (SQLException ignored) {
        }
        return null;
    }
}
