package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.ElectricVehicleDriver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.persistence.DatabaseConnection;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.domain.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RepositoryLoadingRegressionTest {
    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }
    @Test
    void testDriverLoadingDefaultsInvalidEvBatteryToZero() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement stmt = mock(PreparedStatement.class);
        PreparedStatement itemStmt = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        ResultSet itemRs = mock(ResultSet.class);

        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            return sql.contains("FROM order_items") ? itemStmt : stmt;
        });
        when(stmt.executeQuery()).thenReturn(rs);
        when(itemStmt.executeQuery()).thenReturn(itemRs);

        DatabaseConnection.setConnectionSupplier(() -> conn);
        when(rs.next()).thenReturn(true, false);
        when(rs.getInt("driver_id")).thenReturn(9);
        when(rs.getString("driver_name")).thenReturn("EV Driver");
        when(rs.getBoolean("is_available")).thenReturn(true);
        when(rs.getDouble("distance")).thenReturn(3.0);
        when(rs.getDouble("eta_minutes")).thenReturn(6.0);
        when(rs.getString("driver_type")).thenReturn("ELECTRIC");
        when(rs.getDouble("battery_percentage")).thenReturn(-25.0);
        when(rs.getDouble("max_range_km")).thenReturn(100.0);
        when(rs.wasNull()).thenReturn(false);

        DriverRepository driverRepo = new DriverRepository(false);

        driverRepo.syncFromDatabase();
        ElectricVehicleDriver ev = (ElectricVehicleDriver) driverRepo.findById(9);
        assertNotNull(ev);
        assertEquals(0.0, ev.getBatteryPercentage(), 0.001);
    }

    @Test
    void testTerminalHistoricalOrderRestoresDriverAndEvBattery() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement stmt = mock(PreparedStatement.class);
        PreparedStatement itemStmt = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        ResultSet itemRs = mock(ResultSet.class);

        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            return sql.contains("FROM order_items") ? itemStmt : stmt;
        });
        when(stmt.executeQuery()).thenReturn(rs);
        when(itemStmt.executeQuery()).thenReturn(itemRs);

        DatabaseConnection.setConnectionSupplier(() -> conn);
        when(rs.next()).thenReturn(true, false);
        when(rs.getInt("order_id")).thenReturn(301);
        when(rs.getString("customer_username")).thenReturn("Nbogh");
        when(rs.getInt("restaurant_id")).thenReturn(1);
        when(rs.getString("r_name")).thenReturn("Burger King");
        when(rs.getBoolean("is_open")).thenReturn(true);
        when(rs.getString("category")).thenReturn("Fast Food");
        when(rs.getDouble("r_lat")).thenReturn(30.0444);
        when(rs.getDouble("r_lon")).thenReturn(31.2357);
        when(rs.getDouble("total_price")).thenReturn(40.0);
        when(rs.getDouble("final_price")).thenReturn(46.0);
        when(rs.getDouble("delivery_distance")).thenReturn(4.0);
        when(rs.getString("delivery_address")).thenReturn("Nablus");
        when(rs.getString("order_type")).thenReturn("SCHEDULED");
        when(rs.getTimestamp("scheduled_delivery_time"))
                .thenReturn(Timestamp.valueOf(LocalDateTime.now().minusDays(1)));
        when(rs.getBoolean("is_paid")).thenReturn(true);
        when(rs.getString("order_status")).thenReturn("DELIVERED");
        when(rs.getInt("driver_id")).thenReturn(9);
        when(rs.getString("driver_name")).thenReturn("EV Driver");
        when(rs.getBoolean("d_avail")).thenReturn(false);
        when(rs.getDouble("d_dist")).thenReturn(3.0);
        when(rs.getDouble("d_eta")).thenReturn(6.0);
        when(rs.getString("driver_type")).thenReturn("ELECTRIC");
        when(rs.getDouble("battery_percentage")).thenReturn(150.0);
        when(rs.getDouble("max_range_km")).thenReturn(100.0);

        when(itemRs.next()).thenReturn(true, false);
        when(itemRs.getInt("item_id")).thenReturn(1);
        when(itemRs.getString("name")).thenReturn("Burger");
        when(itemRs.getDouble("price")).thenReturn(20.0);
        when(itemRs.getInt("quantity")).thenReturn(2);

        OrderRepository orderRepo = new OrderRepository(false);
        assertDoesNotThrow(orderRepo::syncFromDatabase);
        Order loaded = orderRepo.findById(301);
        assertNotNull(loaded);
        assertEquals(OrderStatus.DELIVERED, loaded.getOrderStatus());
        assertNotNull(loaded.getDriver());
        assertEquals(0.0,
                ((ElectricVehicleDriver) loaded.getDriver()).getBatteryPercentage(), 0.001);
    }

    @Test
    void testRepositoryReadsPropagateConfiguredDatabaseFailures() {
        UserRepository shared1 = new UserRepository();
        DatabaseConnection.setConnectionSupplier(() -> {
            throw new SQLException("Database connection refused");
        });

        assertTrue(DatabaseConnection.isConfigured());
        assertThrows(IllegalStateException.class, shared1::getAllUsers);
        assertThrows(IllegalStateException.class,
                () -> new RestaurantRepository().syncFromDatabase());
        assertThrows(IllegalStateException.class,
                () -> new DriverRepository().syncFromDatabase());
        assertThrows(IllegalStateException.class,
                () -> new OrderRepository().syncFromDatabase());
    }

    @Test
    void testDefaultUserRepositoriesShareWrites() {
        UserRepository shared1 = new UserRepository();
        UserRepository shared2 = new UserRepository();
        User added = new User("SharedUser", "pass", Role.Customer);
        shared1.addUser(added);

        assertNotNull(shared2.findByUsername("SharedUser"));
    }

    @Test
    void testIsolatedUserRepositoryDoesNotSeeSharedWrites() {
        UserRepository shared1 = new UserRepository();
        UserRepository shared2 = new UserRepository();
        User added = new User("SharedUser", "pass", Role.Customer);
        shared1.addUser(added);
        UserRepository isolated = UserRepository.createIsolated();

        assertNull(isolated.findByUsername("SharedUser"));
    }

    @Test
    void testTemporaryStorageResetRestoresSeededUsers() {
        UserRepository shared1 = new UserRepository();
        UserRepository shared2 = new UserRepository();
        User added = new User("SharedUser", "pass", Role.Customer);
        shared1.addUser(added);

        DatabaseConnection.clearTemporaryStorage();
        assertNull(shared1.findByUsername("SharedUser"));
        assertNotNull(shared1.findByUsername("Nbogh"));
    }

    @Test
    void testIsolatedRepositoriesIgnoreConfiguredUrls() throws Exception {
        DatabaseConnection.setDatabaseUrlForTesting("jdbc:postgresql://127.0.0.1:1/unreachable_db");
        RestaurantRepository isolatedRest = RestaurantRepository.createIsolated();
        DriverRepository isolatedDrivers = DriverRepository.createIsolated();
        OrderRepository isolatedOrders = OrderRepository.createIsolated();
        UserRepository isolatedUsers = UserRepository.createIsolated();

        assertDoesNotThrow(isolatedRest::syncFromDatabase);
        assertDoesNotThrow(isolatedDrivers::syncFromDatabase);
        assertDoesNotThrow(isolatedOrders::syncFromDatabase);
        assertNotNull(isolatedUsers.findByUsername("Nbogh"));
        DatabaseConnection.resetConnectionState();
    }

    @Test
    void testAuthoritativeEmptyJdbcResultsClearSeededRepositories() throws Exception {
        DatabaseConnection.setDatabaseUrlForTesting("jdbc:postgresql://127.0.0.1:1/unreachable_db");
        RestaurantRepository isolatedRest = RestaurantRepository.createIsolated();
        DriverRepository isolatedDrivers = DriverRepository.createIsolated();
        OrderRepository isolatedOrders = OrderRepository.createIsolated();
        UserRepository isolatedUsers = UserRepository.createIsolated();
        DatabaseConnection.resetConnectionState();
        Connection conn = mock(Connection.class);
        PreparedStatement stmt = mock(PreparedStatement.class);
        ResultSet emptyRs = mock(ResultSet.class);
        when(conn.prepareStatement(anyString())).thenReturn(stmt);
        when(stmt.executeQuery()).thenReturn(emptyRs);
        when(emptyRs.next()).thenReturn(false);

        DatabaseConnection.setConnectionSupplier(() -> conn);

        isolatedRest.syncFromDatabase();
        isolatedDrivers.syncFromDatabase();
        isolatedOrders.syncFromDatabase();
        assertTrue(isolatedRest.getAllRestaurants().isEmpty(), "Empty DB must clear seeded restaurants");
        assertTrue(isolatedDrivers.getAllDrivers().isEmpty(), "Empty DB must clear seeded drivers");
        assertTrue(isolatedOrders.getAllOrders().isEmpty(), "Empty DB must clear seeded orders");
    }
}