package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.presentation.DatabaseConnection;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

public class OrderRepository implements OrderStorage {
    private static final Logger LOGGER = Logger.getLogger(OrderRepository.class.getName());
    private static final List<Order> sharedOrders = new ArrayList<>();
    private final List<Order> orderList = new ArrayList<>();

    public OrderRepository() {
        List<OrderItem> orderItemList = new ArrayList<>();
        MenuItem menuItem = new MenuItem(1, "Burger", 20.0, true);

        orderItemList.add(new OrderItem(menuItem, 3));
        User customer = new User("Ahmad", "123123", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        restaurant.addMenuItem(menuItem);
        Order order = new Order(1, customer, restaurant, orderItemList, 60.0, 5.0, "Nablus");
        orderList.add(order);
    }

    public List<Order> getAllOrders() {
        return new ArrayList<>(orderList);
    }

    public List<Order> findOrdersByCustomer(String username) {
        List<Order> customerOrders = new ArrayList<>();
        if (username == null || username.isBlank()) {
            return customerOrders;
        }

        String sql = "SELECT o.order_id, o.total_price, o.final_price, o.delivery_distance, " +
                "o.delivery_address, o.order_status, o.is_paid, " +
                "r.restaurant_id, r.name AS r_name, r.is_open, r.category " +
                "FROM orders o " +
                "LEFT JOIN restaurants r ON o.restaurant_id = r.restaurant_id " +
                "WHERE LOWER(o.customer_username) = LOWER(?) " +
                "ORDER BY o.created_at DESC, o.order_id DESC";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, username.trim());
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    int orderId = rs.getInt("order_id");
                    Restaurant restaurant = new Restaurant(
                            rs.getInt("restaurant_id"),
                            rs.getString("r_name") != null ? rs.getString("r_name") : "Restaurant",
                            rs.getBoolean("is_open")
                    );
                    restaurant.setCategory(rs.getString("category") != null ? rs.getString("category") : "Fast Food");

                    List<OrderItem> items = loadOrderItems(conn, orderId);
                    User user = new User(username, "", Role.Customer);

                    Order order = new Order(
                            orderId,
                            user,
                            restaurant,
                            items,
                            rs.getDouble("total_price"),
                            rs.getDouble("delivery_distance"),
                            rs.getString("delivery_address")
                    );
                    order.setFinalPrice(rs.getDouble("final_price"));
                    order.setPaid(rs.getBoolean("is_paid"));

                    String statusStr = rs.getString("order_status");
                    if (statusStr != null) {
                        order.setOrderStatus(OrderStatus.valueOf(statusStr));
                    }
                    customerOrders.add(order);
                }
                return customerOrders;
            }
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Failed to query customer orders from Neon DB, using local cache: {0}", e.getMessage());
        }

        for (Order o : sharedOrders) {
            if (o.getCustomer() != null && username.equalsIgnoreCase(o.getCustomer().getUsername())) {
                customerOrders.add(o);
            }
        }
        return customerOrders;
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
    public void saveOrder(Order order) {
        if (order == null) return;

        boolean updated = false;
        for (int i = 0; i < orderList.size(); i++) {
            if (orderList.get(i).getOrderID() == order.getOrderID()) {
                orderList.set(i, order);
                updated = true;
                break;
            }
        }
        if (!updated) {
            orderList.add(order);
        }

        sharedOrders.removeIf(o -> o.getOrderID() == order.getOrderID());
        sharedOrders.add(0, order);

        saveOrderToDatabase(order);
    }

    private void saveOrderToDatabase(Order order) {
        String orderType = "STANDARD";
        Timestamp scheduledTime = null;
        if (order instanceof ExpressOrder) {
            orderType = "EXPRESS";
        } else if (order instanceof ScheduledOrder scheduledOrder && scheduledOrder.getScheduledDeliveryTime() != null) {
            orderType = "SCHEDULED";
            scheduledTime = Timestamp.valueOf(scheduledOrder.getScheduledDeliveryTime());
        }

        String upsertOrderSql = "INSERT INTO orders (order_id, customer_username, restaurant_id, driver_id, order_type, " +
                "total_price, final_price, delivery_distance, delivery_address, order_status, is_paid, scheduled_delivery_time) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (order_id) DO UPDATE SET " +
                "driver_id = EXCLUDED.driver_id, final_price = EXCLUDED.final_price, " +
                "order_status = EXCLUDED.order_status, is_paid = EXCLUDED.is_paid";

        try (Connection conn = DatabaseConnection.getConnection()) {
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
                stmt.executeUpdate();
            }

            if (order.getOrderItemList() != null && !order.getOrderItemList().isEmpty()) {
                try (PreparedStatement delStmt = conn.prepareStatement("DELETE FROM order_items WHERE order_id = ?")) {
                    delStmt.setInt(1, order.getOrderID());
                    delStmt.executeUpdate();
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
        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Order saved in memory (DB sync skipped/failed): {0}", e.getMessage());
        }
    }

    @Override
    public Order findById(int orderID) {
        for (Order order : orderList) {
            if (order.getOrderID() == orderID) {
                return order;
            }
        }
        for (Order order : sharedOrders) {
            if (order.getOrderID() == orderID) {
                return order;
            }
        }
        return null;
    }
}