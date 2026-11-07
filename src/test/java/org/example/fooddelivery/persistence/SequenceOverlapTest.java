package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.DriverDraft;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.InOrder;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SequenceOverlapTest {
    private static final int MAX_ATTEMPTS = 1024;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    @Test
    void testRestaurantCreationStopsWhenSequenceKeepsOverlapping() throws Exception {
        RestaurantRepository repository = RestaurantRepository.createIsolated();
        List<Restaurant> before = List.copyOf(repository.getAllRestaurants());
        Restaurant draft = new Restaurant(0, "New restaurant", true, 32.2, 35.2);

        assertOverlapRejected("restaurants", "restaurant_id", 1,
                () -> repository.createRestaurant(draft),
                "Catalogue sequence overlaps existing IDs; maintenance is required.");

        assertEquals(before, repository.getAllRestaurants());
    }

    @Test
    void testMenuCreationStopsWhenSequenceKeepsOverlapping() throws Exception {
        RestaurantRepository repository = RestaurantRepository.createIsolated();
        List<Restaurant> before = List.copyOf(repository.getAllRestaurants());
        MenuItem draft = new MenuItem(0, "New dish", 15, true);

        assertOverlapRejected("menu_items", "item_id", 1,
                () -> repository.createMenuItem(1, draft),
                "Catalogue sequence overlaps existing IDs; maintenance is required.");

        assertEquals(before, repository.getAllRestaurants());
    }

    @Test
    void testDriverCreationStopsWhenSequenceKeepsOverlapping() throws Exception {
        DriverRepository repository = DriverRepository.createIsolated();
        List<Driver> before = List.copyOf(repository.getAllDrivers());
        DriverDraft draft = new DriverDraft("CAR", "New driver", true, 0, 0, 15, 25, 85, 120);

        assertOverlapRejected("drivers", "driver_id", 2,
                () -> repository.createDriver(draft),
                "Driver sequence overlaps existing IDs; maintenance is required.");

        assertEquals(before, repository.getAllDrivers());
    }

    private void assertOverlapRejected(String table, String column, int lockKey,
                                       Executable create, String expectedMessage) throws Exception {
        Connection connection = mock(Connection.class);
        String lockSql = "SELECT pg_advisory_xact_lock(731042, " + lockKey + ")";
        String sequenceSql = "SELECT nextval(pg_get_serial_sequence('" + table + "', '" + column + "'))";
        String occupiedSql = "SELECT 1 FROM " + table + " WHERE " + column + " = ?";
        PreparedStatement lock = query(mock(ResultSet.class));
        when(connection.prepareStatement(lockSql)).thenReturn(lock);
        AtomicLong nextId = new AtomicLong(100);
        when(connection.prepareStatement(sequenceSql)).thenAnswer(call -> {
            ResultSet row = mock(ResultSet.class);
            when(row.next()).thenReturn(true);
            when(row.getLong(1)).thenReturn(nextId.getAndIncrement());
            return query(row);
        });
        when(connection.prepareStatement(occupiedSql)).thenAnswer(call -> {
            ResultSet row = mock(ResultSet.class);
            when(row.next()).thenReturn(true);
            return query(row);
        });
        DatabaseConnection.setConnectionSupplier(() -> connection);

        IllegalStateException failure = assertThrows(IllegalStateException.class, create);

        assertEquals(expectedMessage, failure.getMessage());
        verify(connection, times(MAX_ATTEMPTS)).prepareStatement(sequenceSql);
        verify(connection, times(MAX_ATTEMPTS)).prepareStatement(occupiedSql);
        verify(connection, never()).prepareStatement(startsWith("INSERT"));
        verify(connection, never()).prepareStatement(contains("setval"));
        verify(connection, never()).commit();
        InOrder cleanup = inOrder(connection);
        cleanup.verify(connection).rollback();
        cleanup.verify(connection).close();
    }

    private PreparedStatement query(ResultSet result) throws SQLException {
        PreparedStatement statement = mock(PreparedStatement.class);
        when(statement.executeQuery()).thenReturn(result);
        return statement;
    }
}
