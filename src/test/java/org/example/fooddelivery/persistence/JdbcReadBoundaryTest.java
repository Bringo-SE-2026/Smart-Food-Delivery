package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.junit.jupiter.api.*;
import org.example.fooddelivery.domain.Driver;

import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JdbcReadBoundaryTest {
    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    private class Row {
        final Connection connection = mock(Connection.class);
        final PreparedStatement statement = mock(PreparedStatement.class);
        final ResultSet result = mock(ResultSet.class);
        final Map<String, Object> values = new HashMap<>();
        String last;

        Row() throws Exception {
            values.put("driver_id", 1);
            values.put("driver_name", "Driver");
            values.put("distance", 2.0);
            values.put("eta_minutes", 5.0);
            values.put("driver_type", "STANDARD");

            when(connection.prepareStatement(anyString())).thenReturn(statement);
            when(statement.executeQuery()).thenReturn(result);
            when(result.next()).thenReturn(true, false);

            when(result.getString(anyString())).thenAnswer(call -> {
                last = call.getArgument(0);
                return values.get(last);
            });

            when(result.getDouble(anyString())).thenAnswer(call -> {
                last = call.getArgument(0);
                Object value = values.get(last);
                if (value instanceof SQLException e) throw e;
                return value == null ? 0 : ((Number) value).doubleValue();
            });

            when(result.getInt(anyString())).thenAnswer(call -> {
                last = call.getArgument(0);
                Object value = values.get(last);
                return value == null ? 0 : ((Number) value).intValue();
            });

            when(result.wasNull()).thenAnswer(call -> values.get(last) == null);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    @Test
    void testDriverSyncMapsSqlNullSubtypeLimitsToLegacyDefaults() throws Exception {
        for (String type : List.of("BICYCLE", "MOTORCYCLE", "CAR", "EV", "STANDARD")) {
            Row jdbc = new Row();
            jdbc.values.put("driver_type", type);

            DriverRepository repository = new DriverRepository(false);
            repository.syncFromDatabase();
            Driver driver = repository.findById(1);

            assertNotNull(driver);
            assertEquals(2, driver.getDistance());
            assertEquals(5, driver.getEtaMinutes());
            assertFalse(driver.isAvailable());

            if (driver instanceof BicycleDriver bicycle) {
                assertEquals(5, bicycle.getMaxDeliveryDistanceKm());
            }
            if (driver instanceof MotorcycleDriver motorcycle) {
                assertEquals(15, motorcycle.getMaxDeliveryDistanceKm());
            }
            if (driver instanceof CarDriver car) {
                assertEquals(20, car.getMaxOrderItems());
            }
            if (driver instanceof ElectricVehicleDriver electric) {
                assertEquals(0, electric.getBatteryPercentage());
                assertEquals(100, electric.getMaxRangeKm());
            }
        }
    }
}