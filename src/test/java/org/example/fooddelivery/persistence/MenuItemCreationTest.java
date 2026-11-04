package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.ManagerServices;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MenuItemCreationTest {
    private RestaurantRepository repository;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        new RestaurantRepository(true).getAllRestaurants().clear();
        repository = new RestaurantRepository(false);
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        new RestaurantRepository(true).getAllRestaurants().clear();
    }

    private MenuItem item(int id) { return new MenuItem(id, "New meal", 31.25, true); }

    private List<String> state(RestaurantRepository source) {
        return source.getAllRestaurants().stream().map(r -> r.getId() + ":" + r.getName() + ":"
                + r.getMenu().stream().map(m -> m.getId() + ":" + m.getName() + ":"
                + m.getPrice() + ":" + m.isAvailable()).toList()).toList();
    }

    @Test
    void testGeneratedIdsUseGlobalMenuScopeAndRespectExplicitIdsAndIsolatedStorage() {
        repository.createMenuItem(1, item(100));

        MenuItem draft = item(0);
        MenuItem first = repository.createMenuItem(1, draft);
        MenuItem second = repository.createMenuItem(2, item(0));

        assertEquals(101, first.getId());
        assertEquals(102, second.getId());
        assertEquals(4, new RestaurantRepository(false).createMenuItem(1, item(0)).getId());
        assertEquals(0, draft.getId());
        assertEquals(31.25, first.getPrice());
    }

    @Test
    void testSharedConcurrentCreationKeepsEveryGloballyUniqueItem() throws Exception {
        RestaurantRepository a = new RestaurantRepository(true), b = new RestaurantRepository(true);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MenuItem>> calls = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                RestaurantRepository target = i % 2 == 0 ? a : b;
                int restaurantId = i % 2 + 1;
                calls.add(pool.submit(() -> { start.await(); return target.createMenuItem(restaurantId, item(0)); }));
            }
            start.countDown();

            Set<Integer> ids = new HashSet<>();
            for (Future<MenuItem> call : calls) {
                int id = call.get(10, TimeUnit.SECONDS).getId();
                assertTrue(id > 3);
                assertTrue(ids.add(id));
            }
            assertEquals(15, a.getAllRestaurants().stream().mapToInt(r -> r.getMenu().size()).sum());
            assertEquals(state(a), state(b));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void testDuplicateCreationCannotReplaceOrMoveAnotherRestaurantsItem() {
        List<String> before = state(repository);
        MenuItem original = repository.findById(1).getMenu().get(0);

        assertThrows(IllegalArgumentException.class, () -> repository.createMenuItem(2, item(1)));

        assertEquals(before, state(repository));
        assertSame(original, repository.findById(1).getMenu().get(0));
    }

    @Test
    void testConcurrentExplicitCreationHasOneWinnerAcrossSharedRepositories() throws Exception {
        RestaurantRepository a = new RestaurantRepository(true), b = new RestaurantRepository(true);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> calls = new ArrayList<>();
            for (RestaurantRepository target : List.of(a, b)) {
                calls.add(pool.submit(() -> {
                    start.await();
                    try { target.createMenuItem(1, item(100)); return true; }
                    catch (IllegalArgumentException duplicate) { return false; }
                }));
            }
            start.countDown();

            int winners = 0;
            for (Future<Boolean> call : calls) if (call.get(10, TimeUnit.SECONDS)) winners++;
            assertEquals(1, winners);
            assertEquals(1, a.findById(1).getMenu().stream().filter(m -> m.getId() == 100).count());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void testEditingRequiresTheExistingOwnerAndPreservesOtherItems() {
        List<String> before = state(repository);

        assertThrows(IllegalArgumentException.class, () -> repository.saveMenuItem(2, item(1)));
        assertThrows(IllegalArgumentException.class, () -> repository.saveMenuItem(1, item(99)));
        assertEquals(before, state(repository));
        repository.saveMenuItem(1, new MenuItem(1, "Updated", 24.56789, false));

        MenuItem saved = repository.findById(1).getMenu().get(0);
        assertEquals("Updated", saved.getName());
        assertEquals(24.56789, saved.getPrice());
        assertFalse(saved.isAvailable());
        assertEquals(2, repository.findById(1).getMenu().size());
        assertEquals("Margarita", repository.findById(2).getMenu().get(0).getName());
    }

    @Test
    void testStaleRestaurantMetadataEditCannotDiscardANewMenuItem() {
        Restaurant stale = repository.findById(1).copy();
        MenuItem created = repository.createMenuItem(1, item(0));
        stale.setName("Renamed");

        repository.saveRestaurant(stale);

        assertEquals("Renamed", repository.findById(1).getName());
        assertTrue(repository.findById(1).getMenu().stream().anyMatch(m -> m.getId() == created.getId()));
        assertEquals(3, repository.findById(1).getMenu().size());
    }

    @Test
    void testValidationPrecedesConnectionAllocationAndCacheMutation() {
        List<String> before = state(repository);
        DatabaseConnection.setConnectionSupplier(() -> { throw new AssertionError("Unexpected database access"); });

        for (MenuItem invalid : Arrays.asList(null, item(-1), new MenuItem(0, null, 20, true),
                new MenuItem(0, " ", 20, true), new MenuItem(0, "Meal", Double.NaN, true),
                new MenuItem(0, "Meal", Double.POSITIVE_INFINITY, true), new MenuItem(0, "Meal", 0, true))) {
            assertThrows(IllegalArgumentException.class, () -> repository.createMenuItem(1, invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> repository.saveMenuItem(1, item(0)));
        assertThrows(IllegalArgumentException.class, () -> repository.createMenuItem(0, item(0)));
        assertEquals(before, state(repository));
    }

    @Test
    void testMemoryExhaustionNeverWrapsOrChangesTheMenu() {
        repository.createMenuItem(2, item(Integer.MAX_VALUE));
        List<String> before = state(repository);

        assertThrows(IllegalStateException.class, () -> repository.createMenuItem(1, item(0)));
        assertThrows(IllegalStateException.class, () -> repository.createMenuItem(1, item(0)));

        assertEquals(before, state(repository));
    }

    private static class Jdbc {
        final Connection connection = mock(Connection.class);
        final PreparedStatement next = mock(PreparedStatement.class), exists = mock(PreparedStatement.class),
                lock = mock(PreparedStatement.class), write = mock(PreparedStatement.class);
        final ResultSet ids = mock(ResultSet.class), present = mock(ResultSet.class), locked = mock(ResultSet.class);
        Jdbc() throws SQLException {
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                String sql = call.getArgument(0);
                return sql.contains("nextval") ? next : sql.startsWith("SELECT 1") ? exists
                        : sql.contains("pg_advisory") ? lock : write;
            });
            when(next.executeQuery()).thenReturn(ids);
            when(ids.next()).thenReturn(true);
            when(ids.getLong(1)).thenReturn(4L, 5L, 2147483648L);
            when(exists.executeQuery()).thenReturn(present);
            when(present.next()).thenReturn(true, false);
            when(lock.executeQuery()).thenReturn(locked);
            when(write.executeUpdate()).thenReturn(1);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    @Test
    void testMockedJdbcUsesOwnedSequenceStrictInsertAndCommitBeforeCachePublication() throws Exception {
        Jdbc jdbc = new Jdbc();
        doAnswer(call -> {
            assertFalse(repository.findById(1).getMenu().stream().anyMatch(m -> m.getId() == 5));
            return null;
        }).when(jdbc.connection).commit();

        MenuItem created = repository.createMenuItem(1, item(0));

        assertEquals(5, created.getId());
        assertTrue(repository.findById(1).getMenu().stream().anyMatch(m -> m.getId() == 5));
        verify(jdbc.next, times(2)).executeQuery();
        verify(jdbc.connection, times(2)).prepareStatement(contains("nextval(pg_get_serial_sequence('menu_items', 'item_id'))"));
        verify(jdbc.connection).prepareStatement(argThat(sql -> sql.startsWith("INSERT INTO menu_items")
                && !sql.contains("ON CONFLICT")));
        var calls = inOrder(jdbc.lock, jdbc.next, jdbc.write, jdbc.connection);
        calls.verify(jdbc.lock).executeQuery();
        calls.verify(jdbc.next, times(2)).executeQuery();
        calls.verify(jdbc.write).executeUpdate();
        calls.verify(jdbc.connection).commit();
        verify(jdbc.connection, never()).prepareStatement(contains("setval"));
    }

    @Test
    void testMockedJdbcFailureRollsBackWithoutChangingAnyCachedItem() throws Exception {
        List<String> before = state(repository);
        Jdbc jdbc = new Jdbc();
        SQLException duplicate = new SQLException("Duplicate menu ID", "23505");
        when(jdbc.write.executeUpdate()).thenThrow(duplicate);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> repository.createMenuItem(2, item(1)));

        assertSame(duplicate, failure.getCause());
        assertEquals(before, state(repository));
        verify(jdbc.write).setInt(1, 1);
        verify(jdbc.write).setInt(2, 2);
        verifyNoInteractions(jdbc.next);
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void testMockedJdbcMissingOwnershipCannotInsertMoveOrChangeCache() throws Exception {
        List<String> before = state(repository);
        Jdbc jdbc = new Jdbc();
        when(jdbc.write.executeUpdate()).thenReturn(0);

        assertThrows(IllegalArgumentException.class, () -> repository.saveMenuItem(2, item(1)));

        assertEquals(before, state(repository));
        verify(jdbc.connection).prepareStatement(
                "UPDATE menu_items SET name = ?, price = ?, is_available = ? WHERE item_id = ? AND restaurant_id = ?");
        verify(jdbc.write).setInt(4, 1);
        verify(jdbc.write).setInt(5, 2);
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
        verifyNoInteractions(jdbc.next);
    }

    @Test
    void testMockedJdbcSuccessfulEditPublishesAvailabilityOnlyAfterCommit() throws Exception {
        Jdbc jdbc = new Jdbc();
        MenuItem original = repository.findById(1).getMenu().get(0);
        doAnswer(call -> {
            assertSame(original, repository.findById(1).getMenu().get(0));
            assertTrue(original.isAvailable());
            return null;
        }).when(jdbc.connection).commit();

        repository.saveMenuItem(1, new MenuItem(1, "Updated", 24.56789, false));

        MenuItem saved = repository.findById(1).getMenu().get(0);
        assertEquals("Updated", saved.getName());
        assertEquals(24.56789, saved.getPrice());
        assertFalse(saved.isAvailable());
        verify(jdbc.connection).commit();
        verify(jdbc.connection, never()).rollback();
        verifyNoInteractions(jdbc.next);
    }

    @Test
    void testMockedJdbcSequenceExhaustionDoesNotWriteOrChangeCache() throws Exception {
        List<String> before = state(repository);
        Jdbc jdbc = new Jdbc();
        when(jdbc.ids.getLong(1)).thenReturn(2147483648L);

        assertThrows(IllegalStateException.class, () -> repository.createMenuItem(1, item(0)));

        assertEquals(before, state(repository));
        verify(jdbc.write, never()).executeUpdate();
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void testManagerCreationAuthorizesBeforeValidationAndCallsTheStrictApi() {
        RestaurantRepository spy = spy(repository);
        ManagerServices managers = new ManagerServices(spy, new OrderRepository(false),
                new DriverRepository(false), new UserRepository(false));
        clearInvocations(spy);

        assertThrows(SecurityException.class, () -> managers.createMenuItem(null, 0, null));
        assertThrows(SecurityException.class, () -> managers.saveMenuItem(new User("customer", "pass", Role.Customer), 0, null));
        verify(spy, never()).createMenuItem(anyInt(), any());
        verify(spy, never()).saveMenuItem(anyInt(), any());
        Restaurant result = managers.createMenuItem(new User("manager", "pass", Role.Manger), 1, item(0));

        assertSame(spy.findById(1), result);
        verify(spy).createMenuItem(eq(1), any());
        verify(spy, never()).saveMenuItem(anyInt(), any());
        assertEquals(3, result.getMenu().size());
    }
}
