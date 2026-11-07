package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.junit.jupiter.api.Test;
import org.example.fooddelivery.persistence.DatabaseConnection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.time.LocalDateTime;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class RepositoryTest {

    @BeforeEach
    void setUp() {
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.clearTemporaryStorage();
    }
    @Test
    void testUserRepository() {
        UserRepository repo = new UserRepository();

        assertNotNull(repo.findByUsername("Nbogh"));
        assertNull(repo.findByUsername("non_existing_user"));
        assertNull(repo.findByUsername(null));
        assertThrows(IllegalArgumentException.class, () -> repo.addUser(null));
        assertThrows(IllegalArgumentException.class, () -> repo.updateUser(null));
    }

    @Test
    void testRestaurantRepository() {
        RestaurantRepository repo = new RestaurantRepository();
        List<Restaurant> list = repo.getAllRestaurants();

        assertNotNull(list);
        assertFalse(list.isEmpty());
        assertNull(repo.findById(999));

        repo.saveRestaurant(null);
        repo.saveMenuItem(1, null);
    }
    @Test
    void testExtendedRepositoryOperations() {
        UserRepository userRepo = new UserRepository();
        String uname = "Sara_" + System.nanoTime();

        User newUser = new User(
                uname, "pass123", Role.Customer,
                "Sara Ahmad", "0599000000", 32.22, 35.25);

        newUser.setAddress("Nablus");
        userRepo.addUser(newUser);
        assertNotNull(userRepo.findByUsername(uname));

        newUser.setAddress("Rafidia, Nablus");
        userRepo.updateUser(newUser);

        assertEquals("Rafidia, Nablus",
                userRepo.findByUsername(uname).getAddress());
        assertFalse(userRepo.getAllUsers().isEmpty());

        User emptyUser = new User();
        emptyUser.setUsername("Temp_" + System.nanoTime());
        emptyUser.setPassword("1234");
        emptyUser.setRole(Role.Customer);
        emptyUser.setFullName("Temp User");
        emptyUser.setPhone("0590000000");
        emptyUser.setLatitude(32.22);
        emptyUser.setLongitude(35.25);
        emptyUser.setAddress("Nablus");

        assertEquals("Temp User", emptyUser.getFullName());
        assertEquals("0590000000", emptyUser.getPhone());
        assertEquals(32.22, emptyUser.getLatitude());
        assertEquals(35.25, emptyUser.getLongitude());

        RestaurantRepository restRepo = new RestaurantRepository();
        assertDoesNotThrow(restRepo::syncFromDatabase);

        Restaurant autoIdRest = new Restaurant(0, "Auto Rest", true);
        restRepo.createRestaurant(autoIdRest);
        restRepo.createMenuItem(1, new MenuItem(0, "Auto Item", 10.0, true));

        OrderRepository orderRepo = new OrderRepository();
        assertFalse(orderRepo.getAllOrders().isEmpty());
        assertNotNull(orderRepo.findOrdersByCustomer("Ahmad"));
        assertTrue(orderRepo.findOrdersByCustomer(null).isEmpty());
        assertTrue(orderRepo.findOrdersByCustomer("   ").isEmpty());
        assertDoesNotThrow(orderRepo::syncFromDatabase);
        orderRepo.saveOrder(null);

        restRepo.createRestaurant(new Restaurant(5, "Shawarma House", true));
        restRepo.createMenuItem(5, new MenuItem(50, "Shawarma", 15.0, true));
        assertNotNull(restRepo.findById(5));

        DriverRepository driverRepo = new DriverRepository();
        assertDoesNotThrow(driverRepo::syncFromDatabase);
        driverRepo.saveDriver(null);

        driverRepo.saveDriver(new BicycleDriver(10, "Sami", 3.0, 8.0, 5.0));
        driverRepo.saveDriver(new MotorcycleDriver(11, "Fadi", 5.0, 9.0, 15.0));
        driverRepo.saveDriver(new CarDriver(12, "Rami", 6.0, 10.0, 25));
        driverRepo.saveDriver(
                new ElectricVehicleDriver(13, "Hani", 4.0, 8.0, 90.0, 120.0));

        Driver baseDriver = new Driver();
        baseDriver.setDriverID(14);
        baseDriver.setDriverName("Base");
        baseDriver.setDistance(3.0);
        baseDriver.setEtaMinutes(7.0);
        baseDriver.setAvailable(true);
        driverRepo.saveDriver(baseDriver);

        assertNotNull(driverRepo.findById(10));
        assertNotNull(driverRepo.findById(14));
        assertNull(driverRepo.findById(999));
    }

    @Test
    void testDriverRepository() {
        DriverRepository repo = new DriverRepository();
        List<Driver> drivers = repo.getAllDrivers();
        assertNotNull(drivers);
        assertFalse(drivers.isEmpty());
    }

    @Test
    void testOrderRepository() {
        OrderRepository repo = new OrderRepository();
        Order existing = repo.findById(1);

        assertNotNull(existing);
        assertNull(repo.findById(99999));

        User customer = new User("mohammad", "126126", Role.Customer);
        Restaurant restaurant = new Restaurant(10, "mohammad", true);

        Order newOrder = new Order(
                999, customer, restaurant, Collections.emptyList(),
                50.0, 3.0, "Nablus");

        repo.saveOrder(newOrder);
        assertEquals(newOrder, repo.findById(999));

        ScheduledOrder sched = new ScheduledOrder(
                1000, customer, restaurant, Collections.emptyList(),
                40.0, 3.0, "Nablus", LocalDateTime.now().plusHours(2));

        sched.setScheduledDeliveryTime(LocalDateTime.now().plusHours(3));
        repo.saveOrder(sched);
        assertEquals(sched, repo.findById(1000));

        Order emptyOrder = new Order();
        assertEquals(0, emptyOrder.getTotalItemQuantity());
    }

    @Test
    void testDatabaseSyncAndPersistenceWithMockedJdbc() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement stmt = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        ResultSet itemRs = mock(ResultSet.class);
        PreparedStatement itemStmt = mock(PreparedStatement.class);

        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.contains("FROM order_items")) {
                return itemStmt;
            }
            return stmt;
        });

        when(stmt.executeQuery()).thenReturn(rs);
        when(stmt.executeUpdate()).thenReturn(1);
        when(itemStmt.executeQuery()).thenReturn(itemRs);

        try {
            DatabaseConnection.setConnectionSupplier(() -> conn);

            when(rs.next()).thenReturn(true, true, true, true, true, false);
            when(rs.getInt("driver_id")).thenReturn(1, 2, 3, 4, 5);
            when(rs.getString("driver_name")).thenReturn(
                    "D1", "D2", "D3", "D4", "D5");
            when(rs.getBoolean("is_available")).thenReturn(true);
            when(rs.getDouble("distance")).thenReturn(2.0);
            when(rs.getDouble("eta_minutes")).thenReturn(5.0);
            when(rs.getString("driver_type")).thenReturn(
                    "BICYCLE", "MOTORCYCLE", "CAR", "ELECTRIC", "STANDARD");
            when(rs.getDouble("max_delivery_distance_km")).thenReturn(6.0, 15.0);
            when(rs.getInt("max_order_items")).thenReturn(12);
            when(rs.getDouble("battery_percentage")).thenReturn(85.0);
            when(rs.getDouble("max_range_km")).thenReturn(110.0);
            when(rs.wasNull()).thenReturn(false);

            DriverRepository driverRepo = new DriverRepository();
            driverRepo.syncFromDatabase();
            assertEquals(5, driverRepo.getAllDrivers().size());

            driverRepo.saveDriver(new BicycleDriver(1, "D1", 2.0, 5.0, 6.0));
            driverRepo.saveDriver(new MotorcycleDriver(2, "D2", 2.0, 5.0, 15.0));
            driverRepo.saveDriver(new CarDriver(3, "D3", 2.0, 5.0, 12));
            driverRepo.saveDriver(
                    new ElectricVehicleDriver(4, "D4", 2.0, 5.0, 85.0, 110.0));
            driverRepo.saveDriver(new Driver(5, "D5", 2.0, 5.0));

            when(rs.next()).thenReturn(true, true, false);
            when(rs.getInt("restaurant_id")).thenReturn(1, 1);
            when(rs.getString("r_name")).thenReturn("Rest1");
            when(rs.getBoolean("is_open")).thenReturn(true);
            when(rs.getString("category")).thenReturn("Fast Food");
            when(rs.getInt("item_id")).thenReturn(10, 11);
            when(rs.getString("m_name")).thenReturn("Item1", "Item2");
            when(rs.getDouble("price")).thenReturn(12.0, 15.0);
            when(rs.getBoolean("is_available")).thenReturn(true, false);

            RestaurantRepository restRepo = new RestaurantRepository();
            restRepo.syncFromDatabase();
            assertEquals(1, restRepo.getAllRestaurants().size());

            restRepo.saveRestaurant(new Restaurant(1, "Rest1", true));
            restRepo.saveMenuItem(1, new MenuItem(10, "Item1", 12.0, true));

            when(rs.next()).thenReturn(false, true, true, false);
            when(rs.getString("username")).thenReturn("dbuser");
            when(rs.getString("password")).thenReturn("secret");
            when(rs.getString("role")).thenReturn("Customer");
            when(rs.getString("full_name")).thenReturn("DB User");
            when(rs.getString("phone")).thenReturn("0599111222");
            when(rs.getString("address")).thenReturn("Nablus");
            when(rs.getDouble("latitude")).thenReturn(32.22);
            when(rs.getDouble("longitude")).thenReturn(35.25);

            UserRepository userRepo = new UserRepository();
            User u = new User(
                    "dbuser_" + System.nanoTime(), "secret", Role.Customer,
                    "DB User", "059", 32.2, 35.2);

            userRepo.addUser(u);
            User fetched = userRepo.findByUsername("dbuser");
            assertNotNull(fetched);

            userRepo.updateUser(u);
            assertFalse(userRepo.getAllUsers().isEmpty());

            OrderRepository orderRepo = new OrderRepository();
            User cust = new User("dbuser", "secret", Role.Customer);
            Restaurant rest = new Restaurant(1, "Rest1", true);
            MenuItem mi = new MenuItem(10, "Burger", 20.0, true);
            List<OrderItem> items = List.of(new OrderItem(mi, 2));

            ExpressOrder expOrder = new ExpressOrder(
                    501, cust, rest, items, 40.0, 3.0, "Nablus");
            expOrder.setDriver(new BicycleDriver(1, "D1", 2.0, 5.0, 6.0));
            orderRepo.saveOrder(expOrder);

            ScheduledOrder schedOrder = new ScheduledOrder(
                    502, cust, rest, items, 40.0, 3.0, "Nablus",
                    LocalDateTime.now().plusHours(2));
            orderRepo.saveOrder(schedOrder);

            when(rs.next()).thenReturn(true, true, true, false);
            when(rs.getInt("order_id")).thenReturn(501, 502, 503);
            when(rs.getString("customer_username")).thenReturn("dbuser");
            when(rs.getInt("restaurant_id")).thenReturn(1);
            when(rs.getString("r_name")).thenReturn("Rest1");
            when(rs.getBoolean("is_open")).thenReturn(true);
            when(rs.getString("category")).thenReturn("Fast Food");
            when(rs.getDouble("total_price")).thenReturn(40.0);
            when(rs.getDouble("final_price")).thenReturn(45.0);
            when(rs.getDouble("delivery_distance")).thenReturn(3.0);
            when(rs.getString("delivery_address")).thenReturn("Nablus");
            when(rs.getString("order_type")).thenReturn(
                    "EXPRESS", "SCHEDULED", "STANDARD");
            when(rs.getTimestamp("scheduled_delivery_time")).thenReturn(
                    Timestamp.valueOf(LocalDateTime.now().plusHours(2)));
            when(rs.getBoolean("is_paid")).thenReturn(true);
            when(rs.getString("order_status")).thenReturn("CONFIRMED");
            when(rs.getInt("driver_id")).thenReturn(1, 2, 0);
            when(rs.getString("driver_name")).thenReturn("D1", "D2", null);
            when(rs.getBoolean("d_avail")).thenReturn(false);
            when(rs.getDouble("d_dist")).thenReturn(2.0);
            when(rs.getDouble("d_eta")).thenReturn(5.0);
            when(rs.getString("driver_type")).thenReturn("BICYCLE", "CAR", null);

            when(itemRs.next()).thenReturn(
                    true, false, true, false, true, false);
            when(itemRs.getInt("item_id")).thenReturn(10);
            when(itemRs.getString("name")).thenReturn("Burger");
            when(itemRs.getDouble("price")).thenReturn(20.0);
            when(itemRs.getInt("quantity")).thenReturn(2);

            orderRepo.syncFromDatabase();

            when(rs.next()).thenReturn(true, false);
            when(itemRs.next()).thenReturn(true, false);

            List<Order> custOrders = orderRepo.findOrdersByCustomer("dbuser");
            assertFalse(custOrders.isEmpty());
        } finally {
            DatabaseConnection.resetConnectionState();
        }
    }

}
