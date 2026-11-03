package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.Restaurant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OrderCoordinateLoadingTest {
    @BeforeEach void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
    }

    @AfterEach void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    private static class Row {
        final Connection connection = mock(Connection.class);
        final PreparedStatement orders = mock(PreparedStatement.class);
        final PreparedStatement items = mock(PreparedStatement.class);
        final ResultSet result = mock(ResultSet.class);
        final ResultSet itemRows = mock(ResultSet.class);
        final Map<String, Object> coordinates = new HashMap<>();
        private boolean lastWasNull;

        Row() throws SQLException {
            when(connection.prepareStatement(anyString())).thenAnswer(call ->
                    ((String) call.getArgument(0)).contains("FROM order_items") ? items : orders);
            when(orders.executeQuery()).thenReturn(result);
            when(items.executeQuery()).thenReturn(itemRows);
            when(result.next()).thenReturn(true, false);
            when(result.getInt("order_id")).thenReturn(100);
            when(result.getInt("restaurant_id")).thenReturn(1);
            when(result.getString("customer_username")).thenReturn("coordinate-customer");
            when(result.getString("r_name")).thenReturn("Coordinate Kitchen");
            when(result.getString("order_type")).thenReturn("STANDARD");
            when(result.getString("order_status")).thenReturn("PENDING");
            when(result.getDouble(anyString())).thenAnswer(call -> {
                String column = call.getArgument(0);
                if (column.equals("total_price") || column.equals("final_price")) return 20.0;
                if (column.equals("delivery_distance")) return 3.0;
                Object value = coordinates.get(column);
                if (value instanceof SQLException failure) throw failure;
                lastWasNull = value == null;
                return value == null ? 0.0 : (Double) value;
            });
            when(result.wasNull()).thenAnswer(call -> lastWasNull);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    private Restaurant loadRestaurant(Row jdbc, boolean customerRead) throws SQLException {
        OrderRepository repository = OrderRepository.createIsolated();
        Order restored;
        if (customerRead) {
            List<Order> orders = repository.findOrdersByCustomer("coordinate-customer");
            assertEquals(1, orders.size());
            restored = orders.get(0);
        } else {
            repository.syncFromDatabase();
            restored = repository.findById(100);
        }
        assertNotNull(restored);
        verify(jdbc.orders, never()).executeUpdate();
        verify(jdbc.connection, never()).commit();
        return restored.getRestaurant();
    }

    @Test void testZeroLatitudeInPrimaryAliasIsPreservedWithoutFallback() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            
            Row jdbc = new Row();
            jdbc.coordinates.put("r_lat", 0.0); jdbc.coordinates.put("r_lon", 35.0);
            jdbc.coordinates.put("latitude", 42.0);
            
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            
            assertEquals(0.0, restaurant.getLatitude());
            assertEquals(35.0, restaurant.getLongitude());
            verify(jdbc.result, never()).getDouble("latitude");
        }
    }

    @Test void testZeroLongitudeInPrimaryAliasIsPreservedWithoutFallback() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row();
            jdbc.coordinates.put("r_lat", 32.0); jdbc.coordinates.put("r_lon", 0.0);
            jdbc.coordinates.put("longitude", 42.0);
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertEquals(32.0, restaurant.getLatitude());
            assertEquals(0.0, restaurant.getLongitude());
            verify(jdbc.result, never()).getDouble("longitude");
        }
    }

    @Test void testBothZeroCoordinatesRemainPresent() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row();
            jdbc.coordinates.put("r_lat", 0.0); jdbc.coordinates.put("r_lon", 0.0);
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertEquals(0.0, restaurant.getLatitude());
            assertEquals(0.0, restaurant.getLongitude());
            verify(jdbc.result, never()).getDouble("latitude");
            verify(jdbc.result, never()).getDouble("longitude");
        }
    }

    @Test void testSqlNullPrimaryAliasesUseNumericZeroFallback() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row(); 
            jdbc.coordinates.put("latitude", 0.0); jdbc.coordinates.put("longitude", 0.0);
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertEquals(0.0, restaurant.getLatitude());
            assertEquals(0.0, restaurant.getLongitude());
            verify(jdbc.result).getDouble("latitude");
            verify(jdbc.result).getDouble("longitude");
        }
    }

    @Test void testSqlNullPrimaryAliasesUseExistingNonzeroFallback() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row();
            jdbc.coordinates.put("latitude", -33.0); jdbc.coordinates.put("longitude", -70.0);
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertEquals(-33.0, restaurant.getLatitude());
            assertEquals(-70.0, restaurant.getLongitude());
        }
    }

    @Test void testSqlNullInBothAliasesStaysMissing() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row();
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertNull(restaurant.getLatitude());
            assertNull(restaurant.getLongitude());
            verify(jdbc.result).getDouble("latitude");
            verify(jdbc.result).getDouble("longitude");
        }
    }

    @Test void testUnavailablePrimaryAliasesStillUseZeroFallback() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row();
            jdbc.coordinates.put("r_lat", new SQLException("primary alias absent"));
            jdbc.coordinates.put("r_lon", new SQLException("primary alias absent"));
            jdbc.coordinates.put("latitude", 0.0); jdbc.coordinates.put("longitude", 0.0);
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertEquals(0.0, restaurant.getLatitude());
            assertEquals(0.0, restaurant.getLongitude());
        }
    }

    @Test void testUnavailableFallbackAfterSqlNullStaysMissing() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row();
            jdbc.coordinates.put("latitude", new SQLException("fallback column absent"));
            jdbc.coordinates.put("longitude", new SQLException("fallback column absent"));
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertNull(restaurant.getLatitude());
            assertNull(restaurant.getLongitude());
        }
    }

    @Test void testNegativePrimaryCoordinatesRetainPrecedenceOverFallback() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            Row jdbc = new Row();
            jdbc.coordinates.put("r_lat", -33.0); jdbc.coordinates.put("r_lon", -70.0);
            jdbc.coordinates.put("latitude", 42.0); jdbc.coordinates.put("longitude", 42.0);
            Restaurant restaurant = loadRestaurant(jdbc, customerRead);
            assertEquals(-33.0, restaurant.getLatitude());
            assertEquals(-70.0, restaurant.getLongitude());
            verify(jdbc.result, never()).getDouble("latitude");
            verify(jdbc.result, never()).getDouble("longitude");
        }
    }

    @Test void testRangeValidationStillRejectsInvalidCoordinateAlongsideValidZero() throws Exception {
        for (boolean customerRead : new boolean[]{false, true}) {
            for (boolean invalidLatitude : new boolean[]{false, true}) {
                Row jdbc = new Row();
                jdbc.coordinates.put("r_lat", invalidLatitude ? 91.0 : 0.0);
                jdbc.coordinates.put("r_lon", invalidLatitude ? 0.0 : 181.0);
                Restaurant restaurant = loadRestaurant(jdbc, customerRead);
                if (invalidLatitude) {
                    assertNull(restaurant.getLatitude()); assertEquals(0.0, restaurant.getLongitude());
                } else {
                    assertEquals(0.0, restaurant.getLatitude()); assertNull(restaurant.getLongitude());
                }
            }
        }
    }
}
