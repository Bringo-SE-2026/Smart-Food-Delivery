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
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.service.ManagerServices;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
class CatalogCreationTest {
    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        RestaurantRepository.resetSharedStorage();
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
        RestaurantRepository.resetSharedStorage();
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

    @Test
    void concurrentCreationAcrossSharedRepositoriesHasPositiveUniqueGlobalIds() throws Exception {
        RestaurantRepository a = new RestaurantRepository(), b = new RestaurantRepository();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Restaurant>> work = new ArrayList<>();
            for (int i = 0; i < 80; i++) {
                final int n = i;
                work.add(pool.submit(() -> {
                    start.await();
                    RestaurantRepository repo = n % 2 == 0 ? a : b;
                    Restaurant saved = repo.createRestaurant(restaurant(0, "Restaurant " + n));
                    repo.createMenuItem(saved.getId(), item(0, "Dish " + n));
                    return saved;
                }));
            }
            start.countDown();
            Set<Integer> ids = new HashSet<>(), items = new HashSet<>();
            for (Future<Restaurant> future : work) {
                Restaurant result = future.get(10, TimeUnit.SECONDS);
                assertTrue(result.getId() > 2);
                assertTrue(ids.add(result.getId()));
                var menu = b.findById(result.getId()).getMenu();
                assertEquals(1, menu.size());
                assertTrue(menu.get(0).getId() > 3);
                assertTrue(items.add(menu.get(0).getId()));
            }
            assertEquals(82, a.getAllRestaurants().size());
            assertEquals(80, items.size());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void invalidWritesDoNotMutateStorageOrOpenJdbc() {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        DatabaseConnection.setConnectionSupplier(() -> {
            throw new AssertionError("Validation must precede connection");
        });
        for (int id : new int[]{-1, Integer.MIN_VALUE}) {
            assertThrows(IllegalArgumentException.class,
                    () -> repo.createRestaurant(restaurant(id, "Bad")));
            assertThrows(IllegalArgumentException.class,
                    () -> repo.createMenuItem(1, item(id, "Bad")));
        }
        for (String name : Arrays.asList(null, "", "  ")) {
            assertThrows(IllegalArgumentException.class,
                    () -> repo.createRestaurant(restaurant(0, name)));
            assertThrows(IllegalArgumentException.class,
                    () -> repo.createMenuItem(1, item(0, name)));
            assertThrows(IllegalArgumentException.class,
                    () -> repo.saveMenuItem(1, item(1, name)));
        }
        for (double price : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class,
                    () -> repo.createMenuItem(1, new MenuItem(0, "Bad", price, true)));
            assertThrows(IllegalArgumentException.class,
                    () -> repo.saveMenuItem(1, new MenuItem(1, "Bad", price, true)));
        }
        assertThrows(IllegalArgumentException.class,
                () -> repo.saveRestaurant(restaurant(0, "Bad")));
        assertThrows(IllegalArgumentException.class,
                () -> repo.saveMenuItem(1, item(0, "Bad")));
        assertRestaurantEquals(before, repo.findById(1));
    }

    @Test
    void memoryExhaustionFailsWithoutWrappingOrChangingStorage() {
        var repo = RestaurantRepository.createIsolated();
        repo.createRestaurant(restaurant(Integer.MAX_VALUE, "Last"));
        repo.createMenuItem(1, item(Integer.MAX_VALUE, "Last item"));
        assertThrows(IllegalStateException.class,
                () -> repo.createRestaurant(restaurant(0, "Overflow")));
        assertThrows(IllegalStateException.class,
                () -> repo.createMenuItem(1, item(0, "Overflow")));
        assertEquals(3, repo.getAllRestaurants().size());
        assertEquals(3, repo.findById(1).getMenu().size());
        assertEquals(Integer.MAX_VALUE, repo.findById(1).getMenu().get(2).getId());
    }

    @Test
    void concurrentDuplicateExplicitCreationHasExactlyOneWinner() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        var pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> create = () -> {
            start.await();
            try {
                repo.createRestaurant(restaurant(10, "Only one"));
                return true;
            } catch (IllegalArgumentException expected) {
                return false;
            }
        };
        try {
            var a = pool.submit(create);
            var b = pool.submit(create);
            start.countDown();
            assertNotEquals(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertEquals(3, repo.getAllRestaurants().size());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void managerCreationAndEditingRetainAuthorizationAndReturnGeneratedIdentity() {
        var repo = RestaurantRepository.createIsolated();
        var service = new ManagerServices(
                repo, OrderRepository.createIsolated(),
                DriverRepository.createIsolated(), UserRepository.createIsolated());
        User manager = new User("manager", "pass", Role.Manger);
        User customer = new User("customer", "pass", Role.Customer);

        assertThrows(SecurityException.class,
                () -> service.createRestaurant(customer, restaurant(0, "Blocked")));
        assertThrows(SecurityException.class,
                () -> service.createMenuItem(customer, 1, item(0, "Blocked")));

        Restaurant created = service.createRestaurant(manager, restaurant(0, "Created"));
        service.createMenuItem(manager, created.getId(), item(0, "Created dish"));
        created.setName("Edited");
        service.saveRestaurant(manager, created);

        assertEquals("Edited", repo.findById(created.getId()).getName());
        assertEquals(1, repo.findById(created.getId()).getMenu().size());
    }

    @Test
    void jdbcUsesOwnedGlobalSequencesAndCommitsBeforeCacheMutation() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        try (Jdbc db = new Jdbc()) {
            java.util.concurrent.atomic.AtomicInteger commits =
                    new java.util.concurrent.atomic.AtomicInteger();
            doAnswer(call -> {
                if (commits.getAndIncrement() == 0) {
                    assertNull(repo.findById(50));
                } else {
                    assertTrue(repo.findById(1).getMenu().stream().noneMatch(i -> i.getId() == 50));
                }
                return null;
            }).when(db.conn).commit();

            assertEquals(50, repo.createRestaurant(restaurant(0, "DB generated")).getId());
            assertEquals(50, repo.createMenuItem(1, item(0, "DB dish")).getId());
            assertTrue(db.sql.contains(
                    "SELECT nextval(pg_get_serial_sequence('restaurants', 'restaurant_id'))"));
            assertTrue(db.sql.contains(
                    "SELECT nextval(pg_get_serial_sequence('menu_items', 'item_id'))"));
            assertTrue(db.sql.stream().noneMatch(s ->
                    s.contains("ON CONFLICT") || s.contains("MAX(") || s.contains("setval")));

            var order = inOrder(db.conn, db.lock, db.sequence, db.insert);
            order.verify(db.conn).setAutoCommit(false);
            order.verify(db.lock).executeQuery();
            order.verify(db.sequence).executeQuery();
            order.verify(db.insert).executeUpdate();
            order.verify(db.conn).commit();
            verify(db.conn, times(2)).commit();
            verify(db.conn, never()).rollback();
        }
    }

    @Test
    void jdbcSkipsOccupiedExplicitIdsWithoutReseeding() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        try (Jdbc db = new Jdbc()) {
            when(db.values.getLong(1)).thenReturn(1L, 2L, 51L);
            when(db.occupied.next()).thenReturn(true, true, false);
            assertEquals(51, repo.createRestaurant(restaurant(0, "Next free")).getId());
            verify(db.sequence, times(3)).executeQuery();
            verify(db.insert).setInt(1, 51);
            assertEquals("Burger King", repo.findById(1).getName());
        }
    }

    @Test
    void jdbcUpdatesUseExistingIdentityAndOwnershipAndRollbackMissingOrFailedWrites() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            repo.saveRestaurant(restaurant(1, "Edited"));
            repo.saveMenuItem(1, new MenuItem(1, "Edited dish", 20, false));
            assertTrue(db.sql.contains(
                    "UPDATE restaurants SET name = ?, is_open = ?, category = ?, latitude = ?, longitude = ? WHERE restaurant_id = ?"));
            assertTrue(db.sql.contains(
                    "UPDATE menu_items SET name = ?, price = ?, is_available = ? WHERE item_id = ? AND restaurant_id = ?"));
            verify(db.update).setInt(4, 1);
            verify(db.update).setInt(5, 1);
            Restaurant edited = repo.findById(1).copy();

            when(db.update.executeUpdate()).thenReturn(0);
            assertThrows(IllegalArgumentException.class,
                    () -> repo.saveMenuItem(2, item(1, "Move")));
            assertThrows(IllegalArgumentException.class,
                    () -> repo.saveRestaurant(restaurant(55, "Missing")));
            assertNull(repo.findById(55));
            assertRestaurantEquals(edited, repo.findById(1));

            when(db.update.executeUpdate()).thenThrow(new SQLException("write failed"));
            assertThrows(IllegalStateException.class,
                    () -> repo.saveRestaurant(restaurant(1, "Failed")));
            assertThrows(IllegalStateException.class,
                    () -> repo.saveMenuItem(1, item(1, "Failed")));
            assertRestaurantEquals(edited, repo.findById(1));
            verify(db.conn, times(4)).rollback();
            verify(db.insert, never()).executeUpdate();
        }
    }

    @Test
    void jdbcInvalidOrExhaustedSequencesFailBeforeInsertion() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        try (Jdbc db = new Jdbc()) {
            for (long value : new long[]{0, -1, 2147483648L}) {
                when(db.values.getLong(1)).thenReturn(value);
                assertThrows(IllegalStateException.class,
                        () -> repo.createRestaurant(restaurant(0, "Overflow")));
                assertThrows(IllegalStateException.class,
                        () -> repo.createMenuItem(1, item(0, "Overflow")));
            }
            when(db.sequence.executeQuery()).thenThrow(
                    new SQLException("sequence exhausted", "2200H"));
            assertThrows(IllegalStateException.class,
                    () -> repo.createMenuItem(1, item(0, "Exhausted")));
            verify(db.insert, never()).executeUpdate();
            verify(db.conn, times(7)).rollback();
            verify(db.conn, never()).commit();
            assertEquals(2, repo.getAllRestaurants().size());
        }
    }

    @Test
    void jdbcConnectionOrLockFailureCannotChangeCache() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        DatabaseConnection.setConnectionSupplier(() -> {
            throw new SQLException("connection failed");
        });
        assertThrows(IllegalStateException.class,
                () -> repo.createRestaurant(restaurant(0, "Failed")));
        assertThrows(IllegalStateException.class,
                () -> repo.saveMenuItem(1, item(1, "Failed")));
        assertRestaurantEquals(before, repo.findById(1));

        try (Jdbc db = new Jdbc()) {
            when(db.lock.executeQuery()).thenThrow(new SQLException("lock failed"));
            assertThrows(IllegalStateException.class,
                    () -> repo.createMenuItem(1, item(0, "Failed")));
            verify(db.conn).rollback();
            verify(db.sequence, never()).executeQuery();
            verify(db.insert, never()).executeUpdate();
            assertRestaurantEquals(before, repo.findById(1));
        }
    }

    @Test
    void jdbcMissingMigrationAndExhaustionHaveExplicitFailures() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        try (Jdbc db = new Jdbc()) {
            when(db.values.wasNull()).thenReturn(true);
            var missing = assertThrows(IllegalStateException.class,
                    () -> repo.createRestaurant(restaurant(0, "Failed")));
            assertEquals("Catalogue sequence migration is required.", missing.getCause().getMessage());

            when(db.sequence.executeQuery()).thenThrow(new SQLException("exhausted", "2200H"));
            var exhausted = assertThrows(IllegalStateException.class,
                    () -> repo.createMenuItem(1, item(0, "Failed")));
            assertEquals("Catalogue ID space exhausted.", exhausted.getMessage());

            verify(db.insert, never()).executeUpdate();
            verify(db.conn, times(2)).rollback();
            assertEquals(2, repo.getAllRestaurants().size());
        }
    }

    @Test
    void managerWritesDoNotReportPostCommitReloadFailuresAsSaveFailures() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        var service = new ManagerServices(
                repo, OrderRepository.createIsolated(),
                DriverRepository.createIsolated(), UserRepository.createIsolated());
        var manager = new User("manager", "pass", Role.Manger);

        try (Jdbc db = new Jdbc()) {
            Restaurant saved = service.createRestaurant(manager, restaurant(0, "Created"));
            service.createMenuItem(manager, saved.getId(), item(0, "Created dish"));
            saved.setName("Edited");
            service.saveRestaurant(manager, saved);
            service.saveMenuItem(manager, saved.getId(), item(50, "Edited dish"));
            service.toggleRestaurantOpen(manager, repo.findById(saved.getId()));

            var snapshot = repo.snapshotRestaurants();
            Restaurant result = snapshot.stream()
                    .filter(r -> r.getId() == saved.getId()).findFirst().orElseThrow();
            assertEquals("Edited", result.getName());
            assertFalse(result.isOpen());
            assertEquals("Edited dish", result.getMenu().get(0).getName());

            result.setName("Detached");
            result.getMenu().clear();
            assertEquals("Edited", repo.findById(saved.getId()).getName());
            assertEquals(1, repo.findById(saved.getId()).getMenu().size());
            verify(db.conn, times(5)).commit();
            assertTrue(db.sql.stream().noneMatch(sql -> sql.contains("LEFT JOIN")));
        }
    }

    @Test
    void testRestaurantCreationFailureRollsBackWithoutPublishing() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            when(db.values.next()).thenReturn(false);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> repo.createRestaurant(restaurant(0, "Missing sequence")));

            assertEquals("Catalogue sequence returned no value.", failure.getCause().getMessage());
            verify(db.exists, never()).executeQuery();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertRestaurantEquals(before, repo.findById(1));
            assertNull(repo.findById(50));
            assertEquals(2, repo.getAllRestaurants().size());
        }
    }

    @Test
    void testMenuItemCreationFailureRollsBackWithoutPublishing() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            when(db.values.next()).thenReturn(false);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> repo.createMenuItem(1, item(0, "Missing sequence")));

            assertEquals("Catalogue sequence returned no value.", failure.getCause().getMessage());
            verify(db.exists, never()).executeQuery();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertRestaurantEquals(before, repo.findById(1));
            assertNull(repo.findById(50));
            assertEquals(2, repo.getAllRestaurants().size());
        }
    }

    @Test
    void testMenuItemWithNullSequenceCreationFailureRollsBackWithoutPublishing() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            when(db.values.wasNull()).thenReturn(true);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> repo.createMenuItem(1, item(0, "Unconfigured sequence")));

            assertEquals("Catalogue sequence migration is required.", failure.getCause().getMessage());
            verify(db.exists, never()).executeQuery();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertRestaurantEquals(before, repo.findById(1));
            assertNull(repo.findById(50));
            assertEquals(2, repo.getAllRestaurants().size());
        }
    }

    @Test
    void testRestaurantWithZeroRowsCreationFailureRollsBackWithoutPublishing() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            when(db.insert.executeUpdate()).thenReturn(0);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> repo.createRestaurant(restaurant(50, "Not inserted")));

            assertEquals("Restaurant write did not affect exactly one record.", failure.getCause().getMessage());
            verify(db.insert).executeUpdate();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertRestaurantEquals(before, repo.findById(1));
            assertNull(repo.findById(50));
            assertEquals(2, repo.getAllRestaurants().size());
        }
    }

    @Test
    void testMenuItemWithZeroRowsCreationFailureRollsBackWithoutPublishing() throws Exception {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();
        try (Jdbc db = new Jdbc()) {
            when(db.insert.executeUpdate()).thenReturn(0);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> repo.createMenuItem(1, item(50, "Not inserted")));

            assertEquals("Menu item write did not affect exactly one record.", failure.getCause().getMessage());
            verify(db.insert).executeUpdate();
            verify(db.conn).rollback();
            verify(db.conn, never()).commit();
            assertRestaurantEquals(before, repo.findById(1));
            assertNull(repo.findById(50));
            assertEquals(2, repo.getAllRestaurants().size());
        }
    }

    @Test
    void testMenuCreationRejectsMissingParentInMemory() {
        var repo = RestaurantRepository.createIsolated();
        Restaurant before = repo.findById(1).copy();

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> repo.createMenuItem(999, item(0, "Missing parent")));

        assertEquals("Restaurant not found.", failure.getMessage());
        assertNull(repo.findById(999));
        assertRestaurantEquals(before, repo.findById(1));
    }
}
