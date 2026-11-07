package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderRestorationTest {
    private static final LocalDateTime HISTORICAL = LocalDateTime.of(1900, 1, 1, 0, 0);

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
    }
    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    // Mocked JDBC only: verifies restoration mapping and absence of write calls, not a real database.
    private class Rows {
        final Connection conn = mock(Connection.class);
        final PreparedStatement orders = mock(PreparedStatement.class), items = mock(PreparedStatement.class);
        final ResultSet row = mock(ResultSet.class), item = mock(ResultSet.class);
        Rows(String type, String status) throws Exception {
            when(conn.getAutoCommit()).thenReturn(true);
            when(conn.prepareStatement(anyString())).thenAnswer(inv ->
                    ((String) inv.getArgument(0)).contains("FROM order_items") ? items : orders);
            when(orders.executeQuery()).thenReturn(row);
            when(items.executeQuery()).thenReturn(item);
            when(row.getInt("order_id")).thenReturn(100);
            when(row.getInt("restaurant_id")).thenReturn(1);
            when(row.getString("r_name")).thenReturn("Kitchen");
            when(row.getString("customer_username")).thenReturn("customer");
            when(row.getString("order_type")).thenReturn(type);
            when(row.getString("order_status")).thenReturn(status);
            when(row.getTimestamp("scheduled_delivery_time")).thenReturn(Timestamp.valueOf(HISTORICAL));
            when(row.getDouble("total_price")).thenReturn(40.0);
            when(row.getDouble("final_price")).thenReturn(37.25);
            when(row.getDouble("delivery_distance")).thenReturn(3.0);
            when(row.getString("delivery_address")).thenReturn("Nablus");
            when(row.getBoolean("is_paid")).thenReturn(true);
            when(row.getInt("driver_id")).thenReturn(1);
            when(row.getString("driver_name")).thenReturn("Stored driver");
            when(row.getBoolean("d_avail")).thenReturn(false);
            when(row.getDouble("d_dist")).thenReturn(2.0);
            when(row.getDouble("d_eta")).thenReturn(5.0);
            when(row.getString("driver_type")).thenReturn("BICYCLE");
            when(row.getDouble("max_delivery_distance_km")).thenReturn(10.0);
            when(item.getInt("item_id")).thenReturn(1);
            when(item.getString("name")).thenReturn("Meal");
            when(item.getDouble("price")).thenReturn(20.0);
            when(item.getInt("quantity")).thenReturn(2);
            rewind();
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }
        void rewind() throws Exception {
            when(row.next()).thenReturn(true, false);
            when(item.next()).thenReturn(true, false);
        }
    }

    private void assertStoredFields(Order restored, String type, OrderStatus status) {
        assertEquals(switch (type) {
            case "EXPRESS" -> ExpressOrder.class;
            case "SCHEDULED" -> ScheduledOrder.class;
            default -> StandardOrder.class;
        }, restored.getClass());
        assertEquals(100, restored.getOrderID());
        assertEquals("customer", restored.getCustomer().getUsername());
        assertEquals(1, restored.getRestaurant().getId());
        assertEquals(status, restored.getOrderStatus());
        assertTrue(restored.isPaid());
        assertEquals(40, restored.getTotalPrice());
        assertEquals(37.25, restored.getFinalPrice());
        assertEquals(3, restored.getDeliveryDistance());
        assertEquals("Nablus", restored.getDeliveryAddress());
        assertEquals(2, restored.getTotalItemQuantity());
        assertEquals("Meal", restored.getOrderItemList().get(0).getMenuItem().getName());
        assertEquals(1, restored.getDriver().getDriverID());
        assertEquals("Stored driver", restored.getDriver().getDriverName());
        assertFalse(restored.getDriver().isAvailable());
        assertEquals(2, restored.getDriver().getDistance());
        assertEquals(5, restored.getDriver().getEtaMinutes());
        if (restored instanceof ScheduledOrder scheduled) assertEquals(HISTORICAL, scheduled.getScheduledDeliveryTime());
    }

    @Test
    void bothRepositoryReadPathsRestoreEverySubtypeAndStatusUsingOnlyReadsWithoutNotifications() throws Exception {
        AtomicInteger notifications = new AtomicInteger();
        Runnable stop = NotificationRepository.shared()
                .subscribe("customer:customer", notifications::incrementAndGet);

        try {
            for (String type : List.of("STANDARD", "EXPRESS", "SCHEDULED")) {
                for (OrderStatus status : OrderStatus.values()) {
                    Rows jdbc = new Rows(type, status.name());
                    OrderRepository repo = new OrderRepository(false);

                    repo.syncFromDatabase();
                    assertEquals(1, repo.getAllOrders().size());
                    assertStoredFields(repo.findById(100), type, status);

                    jdbc.rewind();
                    List<Order> customerOrders = repo.findOrdersByCustomer("customer");
                    assertEquals(1, customerOrders.size());
                    assertStoredFields(customerOrders.get(0), type, status);

                    verify(jdbc.orders, never()).executeUpdate();
                    verify(jdbc.items, never()).executeUpdate();
                    verify(jdbc.orders, never()).executeBatch();
                    verify(jdbc.items, never()).executeBatch();
                    verify(jdbc.conn, never()).commit();
                    verify(jdbc.conn, never()).prepareStatement(contains("INSERT"));
                    verify(jdbc.conn, never()).prepareStatement(contains("UPDATE"));
                    verify(jdbc.conn, never()).prepareStatement(contains("DELETE"));
                }
            }

            assertEquals(0, notifications.get());
        } finally {
            stop.run();
        }
    }

    @Test
    void testInvalidStoredStatusDoesNotPartiallyReplaceCache() throws Exception {
        Rows invalidStatus = new Rows("STANDARD", "NOT_A_STATUS");
        OrderRepository repo = new OrderRepository(false);
        List<Order> before = repo.getAllOrders();

        assertThrows(IllegalArgumentException.class, repo::syncFromDatabase);
        assertEquals(before, repo.getAllOrders());
        verify(invalidStatus.orders, never()).executeUpdate();
    }

    @Test
    void testMissingScheduledTimeDoesNotPartiallyReplaceCache() throws Exception {
        Rows missingTime = new Rows("SCHEDULED", "DELIVERED");
        when(missingTime.row.getTimestamp("scheduled_delivery_time")).thenReturn(null);
        OrderRepository repo = new OrderRepository(false);
        List<Order> before = repo.getAllOrders();

        assertThrows(IllegalStateException.class, repo::syncFromDatabase);
        assertEquals(before, repo.getAllOrders());
        verify(missingTime.orders, never()).executeUpdate();
    }


}
