package org.example.fooddelivery.persistence;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.stream.IntStream;
import static org.junit.jupiter.api.Assertions.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import static org.mockito.Mockito.*;
class CatalogCreationTest {
    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    private static Restaurant restaurant(int id, String name) {
        return new Restaurant(id, name, true, "Food", 32.22, 35.25);
    }

    private static MenuItem item(int id, String name) {
        return new MenuItem(id, name, 10, true);
    }

    @Test
    void testCatalogueStoragesKeepGeneratedAndExplicitRecordsIndependent() {
        var a = new RestaurantRepository(false); var b = new RestaurantRepository(false);
        a.createRestaurant(restaurant(500, "Explicit"));
        a.createMenuItem(500, item(900, "Explicit dish"));

        assertEquals(3, b.createRestaurant(restaurant(0, "Independent")).getId());
        assertEquals(4, b.createMenuItem(1, item(0, "Independent dish")).getId());
        assertNull(b.findById(500));
        assertEquals("Explicit", a.findById(500).getName());
        assertEquals("Explicit dish", a.findById(500).getMenu().get(0).getName());
    }

    @Test
    void testGeneratedCatalogueIdsAdvancePastExplicitRestaurantAndItemIds() {
        var a = new RestaurantRepository(false); var b = new RestaurantRepository(false);
        a.createRestaurant(restaurant(500, "Explicit"));
        a.createMenuItem(500, item(900, "Explicit dish"));

        assertEquals(501, a.createRestaurant(restaurant(0, "Generated")).getId());
        assertEquals(901, a.createMenuItem(1, item(0, "Generated dish")).getId());
    }

    @Test
    void duplicateCreationPreservesAllOriginalFieldsAndMenus() {
        var repo = new RestaurantRepository(false);
        Restaurant before = repo.findById(1).copy();
        Restaurant collision = restaurant(1, "Replacement"); collision.addMenuItem(item(100, "Replacement dish"));
        assertThrows(IllegalArgumentException.class, () -> repo.createRestaurant(collision));
        assertRestaurantEquals(before, repo.findById(1));
        assertThrows(IllegalArgumentException.class, () -> repo.createMenuItem(1, new MenuItem(1, "Replacement", 99, false)));
        assertThrows(IllegalArgumentException.class, () -> repo.createMenuItem(2, item(1, "Global collision")));
        assertRestaurantEquals(before, repo.findById(1));
        assertEquals(1, repo.findById(2).getMenu().size());
        Restaurant menuCollision = restaurant(10, "New parent"); menuCollision.addMenuItem(item(1, "Stolen"));
        assertThrows(IllegalArgumentException.class, () -> repo.createRestaurant(menuCollision));
        assertNull(repo.findById(10));
        assertRestaurantEquals(before, repo.findById(1));
        Restaurant internalDuplicate = restaurant(10, "Invalid parent");
        internalDuplicate.addMenuItem(item(10, "A")); internalDuplicate.addMenuItem(item(10, "B"));
        assertThrows(IllegalArgumentException.class, () -> repo.createRestaurant(internalDuplicate));
        assertNull(repo.findById(10));
    }

    @Test
    void updatesPreserveMenuAndIdentityAndNeverCreateOrMoveItems() {
        var repo = new RestaurantRepository(false);
        Restaurant saved = restaurant(1, "Renamed"); saved.setOpen(false);
        saved.addMenuItem(item(999, "Cannot replace menu through parent update"));
        repo.saveRestaurant(saved);
        assertEquals("Renamed", repo.findById(1).getName()); assertFalse(repo.findById(1).isOpen());
        assertEquals(List.of(1, 2), repo.findById(1).getMenu().stream().map(MenuItem::getId).toList());
        repo.saveMenuItem(1, new MenuItem(1, "Edited", 15, false));
        assertEquals("Edited", repo.findById(1).getMenu().get(0).getName());
        assertEquals(15, repo.findById(1).getMenu().get(0).getPrice());
        assertFalse(repo.findById(1).getMenu().get(0).isAvailable());
        assertThrows(IllegalArgumentException.class, () -> repo.saveMenuItem(2, item(1, "Move")));
        assertThrows(IllegalArgumentException.class, () -> repo.saveMenuItem(1, item(999, "Missing")));
        assertThrows(IllegalArgumentException.class, () -> repo.saveRestaurant(restaurant(999, "Missing")));
        assertNull(repo.findById(999)); assertEquals("Edited", repo.findById(1).getMenu().get(0).getName());
    }

    private static void assertRestaurantEquals(Restaurant expected, Restaurant actual) {
        assertEquals(expected.getId(), actual.getId()); assertEquals(expected.getName(), actual.getName());
        assertEquals(expected.isOpen(), actual.isOpen()); assertEquals(expected.getCategory(), actual.getCategory());
        assertEquals(expected.getLatitude(), actual.getLatitude()); assertEquals(expected.getLongitude(), actual.getLongitude());
        assertEquals(expected.getMenu().size(), actual.getMenu().size());
        IntStream.range(0, expected.getMenu().size()).forEach(i -> {
            MenuItem a = expected.getMenu().get(i), b = actual.getMenu().get(i);
            assertEquals(a.getId(), b.getId()); assertEquals(a.getName(), b.getName());
            assertEquals(a.getPrice(), b.getPrice()); assertEquals(a.isAvailable(), b.isAvailable());
        });
    }
    private static final class Jdbc implements AutoCloseable {
        final Connection conn = mock(Connection.class);
        final PreparedStatement insert = mock(PreparedStatement.class), update = mock(PreparedStatement.class),
                sequence = mock(PreparedStatement.class), exists = mock(PreparedStatement.class), lock = mock(PreparedStatement.class);
        final ResultSet values = mock(ResultSet.class), occupied = mock(ResultSet.class), locked = mock(ResultSet.class);
        final List<String> sql = new ArrayList<>();

        Jdbc() throws SQLException {
            when(conn.prepareStatement(anyString())).thenAnswer(call -> {
                String text = call.getArgument(0); sql.add(text);
                if (text.contains("pg_advisory")) return lock;
                if (text.contains("nextval")) return sequence;
                if (text.startsWith("SELECT 1")) return exists;
                if (text.startsWith("UPDATE")) return update;
                if (text.startsWith("INSERT")) return insert;
                throw new AssertionError("Unexpected SQL: " + text);
            });
            when(lock.executeQuery()).thenReturn(locked);
            when(sequence.executeQuery()).thenReturn(values); when(values.next()).thenReturn(true);
            when(values.getLong(1)).thenReturn(50L);
            when(exists.executeQuery()).thenReturn(occupied); when(occupied.next()).thenReturn(false);
            when(insert.executeUpdate()).thenReturn(1); when(update.executeUpdate()).thenReturn(1);
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }

        public void close() { DatabaseConnection.resetConnectionState(); }
    }

    @Test
    void jdbcDuplicateAndPartialParentMenuFailureRollbackWithoutCacheChanges() throws Exception {
        var repo = new RestaurantRepository(false); Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            SQLException duplicate = new SQLException("duplicate key", "23505");
            when(db.insert.executeUpdate()).thenThrow(duplicate);
            var failure = assertThrows(IllegalStateException.class, () -> repo.createRestaurant(restaurant(1, "Overwrite")));
            assertSame(duplicate, failure.getCause()); assertRestaurantEquals(before, repo.findById(1));
            assertThrows(IllegalStateException.class, () -> repo.createMenuItem(2, item(1, "Steal")));
            assertRestaurantEquals(before, repo.findById(1));
            Restaurant parent = restaurant(70, "Parent"); parent.addMenuItem(item(71, "A")); parent.addMenuItem(item(72, "B"));
            doReturn(1, 1).doThrow(new SQLException("last item failed")).when(db.insert).executeUpdate();
            assertThrows(IllegalStateException.class, () -> repo.createRestaurant(parent));
            assertNull(repo.findById(70)); verify(db.conn, times(3)).rollback(); verify(db.conn, never()).commit();
            verify(db.sequence, never()).executeQuery();
        }
    }

    @Test
    void jdbcCommitFailureRetainsCacheAndRollbackFailureRetainsOriginalCause() throws Exception {
        var repo = new RestaurantRepository(false); Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            SQLException commit = new SQLException("commit failed"), rollback = new SQLException("rollback failed");
            doThrow(commit).when(db.conn).commit(); doThrow(rollback).when(db.conn).rollback();
            var failure = assertThrows(IllegalStateException.class, () -> repo.createRestaurant(restaurant(0, "Failed")));
            assertSame(commit, failure.getCause()); assertSame(rollback, commit.getSuppressed()[0]);
            assertNull(repo.findById(50)); assertRestaurantEquals(before, repo.findById(1));
        }
    }
}