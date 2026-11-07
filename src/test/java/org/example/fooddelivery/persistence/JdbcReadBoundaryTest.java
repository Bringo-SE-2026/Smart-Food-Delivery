package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JdbcReadBoundaryTest {
    @BeforeEach void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
    }

    @AfterEach void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    private class Row {
        final Connection connection = mock(Connection.class);
        final PreparedStatement statement = mock(PreparedStatement.class), items = mock(PreparedStatement.class);
        final ResultSet result = mock(ResultSet.class), itemRows = mock(ResultSet.class);
        final Map<String, Object> values = new HashMap<>();
        String last;

        Row() throws Exception {
            values.put("order_id", 100);
            values.put("restaurant_id", 1);
            values.put("driver_id", 1);
            values.put("driver_name", "Driver");
            values.put("distance", 2.0);
            values.put("eta_minutes", 5.0);
            values.put("d_dist", 2.0);
            values.put("d_eta", 5.0);
            values.put("order_type", "STANDARD");
            values.put("total_price", 20.0);
            values.put("final_price", 25.0);
            values.put("delivery_distance", 3.0);
            values.put("delivery_address", "Nablus");
            values.put("driver_type", "STANDARD");

            when(connection.prepareStatement(anyString())).thenAnswer(c ->
                    ((String) c.getArgument(0)).contains("FROM order_items") ? items : statement);
            when(statement.executeQuery()).thenReturn(result);
            when(items.executeQuery()).thenReturn(itemRows);
            when(result.next()).thenReturn(true, false);

            when(result.getString(anyString())).thenAnswer(c -> {
                last = c.getArgument(0);
                return values.get(last);
            });
            when(result.getDouble(anyString())).thenAnswer(c -> {
                last = c.getArgument(0);
                Object value = values.get(last);
                if (value instanceof SQLException e) throw e;
                return value == null ? 0 : ((Number) value).doubleValue();
            });
            when(result.getInt(anyString())).thenAnswer(c -> {
                last = c.getArgument(0);
                Object value = values.get(last);
                return value == null ? 0 : ((Number) value).intValue();
            });
            when(result.wasNull()).thenAnswer(c -> values.get(last) == null);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    @Test void testDriverSyncMapsSqlNullSubtypeLimitsToLegacyDefaults() throws Exception {
        for (String type : List.of("BICYCLE", "MOTORCYCLE", "CAR", "EV", "STANDARD")) {
            Row jdbc = new Row();
            jdbc.values.put("driver_type", type);
            DriverRepository repository = DriverRepository.createIsolated();
            repository.syncFromDatabase();
            Driver driver = repository.findById(1);
            assertNotNull(driver);
            assertEquals(2, driver.getDistance());
            assertEquals(5, driver.getEtaMinutes());
            assertFalse(driver.isAvailable());
            if (driver instanceof BicycleDriver bicycle) assertEquals(5, bicycle.getMaxDeliveryDistanceKm());
            if (driver instanceof MotorcycleDriver motorcycle) assertEquals(15, motorcycle.getMaxDeliveryDistanceKm());
            if (driver instanceof CarDriver car) assertEquals(20, car.getMaxOrderItems());
            if (driver instanceof ElectricVehicleDriver electric) {
                assertEquals(0, electric.getBatteryPercentage());
                assertEquals(100, electric.getMaxRangeKm());
            }
        }
    }

    @Test void testRestaurantSyncMergesRepeatedParentRowsAndIgnoresMissingMenuItem() throws Exception {
        Row jdbc = new Row();
        jdbc.values.put("r_name", "Kitchen");
        jdbc.values.put("latitude", 32.0);
        jdbc.values.put("longitude", 35.0);
        when(jdbc.result.next()).thenReturn(true, true, false);
        when(jdbc.result.getInt("item_id")).thenReturn(0, 10);
        when(jdbc.result.wasNull()).thenReturn(false);
        jdbc.values.put("m_name", "Meal");
        jdbc.values.put("price", 20.0);
        RestaurantRepository repository = RestaurantRepository.createIsolated();
        repository.syncFromDatabase();
        assertEquals(1, repository.getAllRestaurants().size());
        assertEquals(1, repository.findById(1).getMenu().size());
        assertEquals(10, repository.findById(1).getMenu().get(0).getId());
        assertEquals("Uncategorized", repository.findById(1).getCategory());
    }

    @Test void testRestaurantSyncLeavesInvalidLegacyCoordinatesUnavailable() throws Exception {
        for (double[] coordinates : new double[][]{
                {Double.NaN, Double.NaN}, {-90.1, -180.1}, {90.1, 180.1}}) {
            Row jdbc = new Row();
            jdbc.values.put("latitude", coordinates[0]);
            jdbc.values.put("longitude", coordinates[1]);
            RestaurantRepository repository = RestaurantRepository.createIsolated();
            repository.syncFromDatabase();
            assertNull(repository.findById(1).getLatitude());
            assertNull(repository.findById(1).getLongitude());
        }
    }

    @Test void testRestaurantSyncSupportsMissingOptionalCoordinateColumns() throws Exception {
        Row jdbc = new Row();
        jdbc.values.put("latitude", new SQLException("optional column unavailable"));
        jdbc.values.put("longitude", new SQLException("optional column unavailable"));
        RestaurantRepository repository = RestaurantRepository.createIsolated();
        repository.syncFromDatabase();
        assertNull(repository.findById(1).getLatitude());
        assertNull(repository.findById(1).getLongitude());
        assertTrue(repository.findById(1).getMenu().isEmpty());
    }

    @Test void testOrderSyncReadsCoordinateFallbackAndDefaultsMissingNamesAndStatus() throws Exception {
        Row jdbc = new Row();
        jdbc.values.put("r_lat", new SQLException("alias absent"));
        jdbc.values.put("r_lon", new SQLException("alias absent"));
        jdbc.values.put("latitude", 32.0);
        jdbc.values.put("longitude", 35.0);
        jdbc.values.remove("driver_name");
        OrderRepository repository = OrderRepository.createIsolated();
        repository.syncFromDatabase();
        Order order = repository.findById(100);
        assertEquals("Customer", order.getCustomer().getUsername());
        assertEquals("Restaurant", order.getRestaurant().getName());
        assertEquals("Fast Food", order.getRestaurant().getCategory());
        assertEquals(32.0, order.getRestaurant().getLatitude());
        assertEquals(35.0, order.getRestaurant().getLongitude());
        assertEquals("Driver #1", order.getDriver().getDriverName());
        assertEquals(OrderStatus.PENDING, order.getOrderStatus());
    }

    @Test void testOrderSyncRejectsOutOfRangeLegacyCoordinatesWithoutReplacingThem() throws Exception {
        for (double[] coordinates : new double[][]{
                {Double.NaN, Double.NaN}, {-90.1, -180.1}, {90.1, 180.1}}) {
            Row jdbc = new Row();
            jdbc.values.put("r_lat", coordinates[0]);
            jdbc.values.put("r_lon", coordinates[1]);
            OrderRepository repository = OrderRepository.createIsolated();
            repository.syncFromDatabase();
            assertNull(repository.findById(100).getRestaurant().getLatitude());
            assertNull(repository.findById(100).getRestaurant().getLongitude());
        }
    }

    @Test void testOrderSyncSupportsSqlNullAndNonpositiveUnassignedDriverIds() throws Exception {
        for (Integer id : Arrays.asList(null, 0, -1)) {
            Row jdbc = new Row();
            jdbc.values.put("driver_id", id);
            OrderRepository repository = OrderRepository.createIsolated();
            repository.syncFromDatabase();
            assertNull(repository.findById(100).getDriver());
            assertNull(repository.findById(100).getCreatedAt());
        }
    }

    @Test void testTransactionEligibilityRejectsSubclassAndMissingDriverRepository() throws Exception {
        Row jdbc = new Row();
        OrderRepository orders = OrderRepository.createIsolated();
        DriverRepository drivers = DriverRepository.createIsolated();
        assertFalse(orders.isTransactionalWith(null));
        assertFalse(new OrderRepository(false) {}.isTransactionalWith(drivers));
        assertFalse(orders.isTransactionalWith(new DriverRepository(false) {}));
        assertTrue(orders.isTransactionalWith(drivers));
    }

    @Test
    void testRestaurantSyncDistinguishesSqlNullCoordinatesFromZero() throws Exception {
        Row jdbc = new Row();
        jdbc.values.put("r_name", "Kitchen");
        RestaurantRepository repository = RestaurantRepository.createIsolated();

        repository.syncFromDatabase();

        Restaurant restored = repository.findById(1);
        assertNull(restored.getLatitude());
        assertNull(restored.getLongitude());
        assertTrue(restored.getMenu().isEmpty());
        verify(jdbc.result).getDouble("latitude");
        verify(jdbc.result).getDouble("longitude");
        verify(jdbc.result).close();
        verify(jdbc.connection).close();
    }
}
