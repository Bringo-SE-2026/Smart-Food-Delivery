package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.OrderService;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StrictOrderCreationTest {
    private final User customer = new User("strict-create", "pass", Role.Customer);
    private final Restaurant restaurant = new Restaurant(10, "Kitchen", true);
    private final MenuItem meal = new MenuItem(10, "Meal", 20, true);

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        OrderRepository.resetSharedStorage();
        restaurant.addMenuItem(meal);
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        OrderRepository.resetSharedStorage();
    }

    private Order order(int id, int quantity) {
        return new StandardOrder(id, customer, restaurant, List.of(new OrderItem(meal, quantity)),
                quantity * 20, 3, "Nablus");
    }

    @Test
    void testEveryOrderTypeUsesAllocatedPositiveIdsAndStrictInsertionBeforeNotification() {
        OrderRepository repository = spy(new OrderRepository(false));
        OrderObserver observer = mock(OrderObserver.class);
        OrderService service = new OrderService(repository);
        service.addObserver(observer);
        Clock fixed = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

        try (var clocks = mockStatic(Clock.class, CALLS_REAL_METHODS)) {
            clocks.when(Clock::systemDefaultZone).thenReturn(fixed);
            List<Order> created = List.of(
                    service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 2)), 3, "Nablus"),
                    service.createExpressOrder(customer, restaurant, List.of(new OrderItem(meal, 2)), 3, "Nablus"),
                    service.createScheduledOrder(customer, restaurant, List.of(new OrderItem(meal, 2)), 3,
                            "Nablus", LocalDateTime.of(2026, 1, 2, 12, 0)));

            assertEquals(List.of(2, 3, 4), created.stream().map(Order::getOrderID).toList());
            assertInstanceOf(StandardOrder.class, created.get(0));
            assertInstanceOf(ExpressOrder.class, created.get(1));
            assertInstanceOf(ScheduledOrder.class, created.get(2));
            var calls = inOrder(repository, observer);
            for (Order saved : created) {
                assertSame(saved, repository.findById(saved.getOrderID()));
                calls.verify(repository).insertOrder(saved);
                calls.verify(observer).update(saved);
            }
            verify(repository, times(3)).allocateOrderId();
            verify(repository, never()).saveOrder(any());
        }
    }

    @Test
    void testConcurrentCreationAcrossSharedRepositoriesKeepsEveryOrder() throws Exception {
        OrderRepository a = new OrderRepository(true), b = new OrderRepository(true);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Order>> calls = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                OrderService service = new OrderService(i % 2 == 0 ? a : b);
                calls.add(pool.submit(() -> {
                    start.await();
                    return service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 2)), 3, "Nablus");
                }));
            }
            start.countDown();

            Set<Integer> ids = new HashSet<>();
            for (Future<Order> call : calls) {
                Order saved = call.get(10, TimeUnit.SECONDS);
                assertTrue(saved.getOrderID() > 0);
                assertTrue(ids.add(saved.getOrderID()));
                assertSame(saved, b.findById(saved.getOrderID()));
            }
            assertEquals(13, a.getAllOrders().size());
            assertEquals(a.getAllOrders(), b.getAllOrders());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void testDuplicateInsertionPreservesOriginalOrderAndItems() {
        OrderRepository repository = new OrderRepository(false);
        Order original = order(20, 2);
        Driver driver = new Driver(4, "Assigned", 2, 5);
        driver.setAvailable(false);
        original.setDriver(driver);
        original.setFinalPrice(55);
        original.setPaid(true);
        repository.insertOrder(original);

        assertThrows(IllegalStateException.class, () -> repository.insertOrder(order(20, 8)));

        assertSame(original, repository.findById(20));
        assertEquals(2, repository.getAllOrders().size());
        assertEquals(40, original.getTotalPrice());
        assertEquals(55, original.getFinalPrice());
        assertTrue(original.isPaid());
        assertEquals(OrderStatus.PENDING, original.getOrderStatus());
        assertSame(driver, original.getDriver());
        assertFalse(driver.isAvailable());
        assertEquals(1, original.getOrderItemList().size());
        assertEquals(2, original.getOrderItemList().get(0).getQuantity());
        assertEquals("Meal", original.getOrderItemList().get(0).getMenuItem().getName());
    }

    @Test
    void testConcurrentExplicitDuplicateHasExactlyOneWinner() throws Exception {
        OrderRepository a = new OrderRepository(true), b = new OrderRepository(true);
        int id = a.allocateOrderId();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Order>> calls = new ArrayList<>();
            for (OrderRepository repository : List.of(a, b)) {
                calls.add(pool.submit(() -> {
                    start.await();
                    Order candidate = order(id, 2);
                    try { repository.insertOrder(candidate); return candidate; }
                    catch (IllegalStateException duplicate) { return null; }
                }));
            }
            start.countDown();

            int winners = 0;
            for (Future<Order> call : calls) {
                Order saved = call.get(10, TimeUnit.SECONDS);
                if (saved != null) {
                    winners++;
                    assertSame(saved, a.findById(id));
                }
            }
            assertEquals(1, winners);
            assertEquals(2, a.getAllOrders().size());
        } finally {
            pool.shutdownNow();
        }
    }

    private static class JdbcWrite {
        final Connection connection = mock(Connection.class);
        final PreparedStatement orders = mock(PreparedStatement.class), items = mock(PreparedStatement.class);
        JdbcWrite() throws SQLException {
            when(connection.prepareStatement(startsWith("INSERT INTO orders"))).thenReturn(orders);
            when(connection.prepareStatement(startsWith("INSERT INTO order_items"))).thenReturn(items);
            when(connection.prepareStatement(startsWith("DELETE FROM order_items"))).thenReturn(items);
            when(orders.executeUpdate()).thenReturn(1);
            when(items.executeBatch()).thenReturn(new int[]{1});
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    @Test
    void testMockedJdbcDuplicateRollsBackBeforeAnyItemChangesOrCacheMutation() throws Exception {
        OrderRepository repository = new OrderRepository(false);
        List<Order> before = repository.getAllOrders();
        JdbcWrite jdbc = new JdbcWrite();
        SQLException duplicate = new SQLException("Duplicate primary key", "23505");
        when(jdbc.orders.executeUpdate()).thenThrow(duplicate);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> repository.insertOrder(order(20, 2)));

        assertSame(duplicate, failure.getCause());
        assertEquals(before, repository.getAllOrders());
        verify(jdbc.connection).prepareStatement(argThat(sql ->
                sql.startsWith("INSERT INTO orders") && !sql.contains("ON CONFLICT")));
        verify(jdbc.connection, never()).prepareStatement(startsWith("DELETE"));
        verify(jdbc.connection, never()).prepareStatement(startsWith("INSERT INTO order_items"));
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void testMockedJdbcItemFailureRollsBackOrderAndDoesNotCacheIt() throws Exception {
        OrderRepository repository = new OrderRepository(false);
        List<Order> before = repository.getAllOrders();
        JdbcWrite jdbc = new JdbcWrite();
        SQLException itemFailure = new SQLException("Item insert failed");
        when(jdbc.items.executeBatch()).thenThrow(itemFailure);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> repository.insertOrder(order(20, 2)));

        assertSame(itemFailure, failure.getCause());
        assertEquals(before, repository.getAllOrders());
        assertNull(repository.findById(20));
        verify(jdbc.orders).executeUpdate();
        verify(jdbc.items).executeBatch();
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void testMockedJdbcCreationCommitsThenExistingUpdatesStillUseUpsert() throws Exception {
        OrderRepository repository = new OrderRepository(false);
        JdbcWrite jdbc = new JdbcWrite();
        Order original = order(20, 2);

        repository.insertOrder(original);
        assertSame(original, repository.findById(20));
        verify(jdbc.connection).commit();
        verify(jdbc.connection, never()).prepareStatement(startsWith("DELETE"));
        Order updated = original.copy();
        updated.setFinalPrice(65);
        updated.setPaid(true);
        updated.setOrderStatus(OrderStatus.CONFIRMED);
        repository.saveOrder(updated);

        assertEquals(65, original.getFinalPrice());
        assertTrue(original.isPaid());
        assertEquals(OrderStatus.CONFIRMED, original.getOrderStatus());
        verify(jdbc.connection, times(2)).commit();
        verify(jdbc.connection).prepareStatement(contains("ON CONFLICT"));
        verify(jdbc.connection).prepareStatement(startsWith("DELETE FROM order_items"));
    }

    @Test
    void testMockedJdbcZeroRowInsertionCannotBeReportedOrCachedAsSuccess() throws Exception {
        OrderRepository repository = new OrderRepository(false);
        List<Order> before = repository.getAllOrders();
        JdbcWrite jdbc = new JdbcWrite();
        when(jdbc.orders.executeUpdate()).thenReturn(0);

        assertThrows(IllegalStateException.class, () -> repository.insertOrder(order(20, 2)));

        assertEquals(before, repository.getAllOrders());
        verify(jdbc.items, never()).executeBatch();
        verify(jdbc.connection).rollback();
        verify(jdbc.connection, never()).commit();
    }

    @Test
    void testAllCreationFailuresPropagateWithoutUpdateOrSuccessNotification() {
        OrderStorage storage = mock(OrderStorage.class);
        when(storage.allocateOrderId()).thenReturn(100);
        IllegalStateException failure = new IllegalStateException("Insertion failed");
        doThrow(failure).when(storage).insertOrder(any());
        OrderObserver observer = mock(OrderObserver.class);
        OrderService service = new OrderService(storage);
        service.addObserver(observer);
        Clock fixed = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

        try (var clocks = mockStatic(Clock.class, CALLS_REAL_METHODS)) {
            clocks.when(Clock::systemDefaultZone).thenReturn(fixed);
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 2)), 3, "Nablus")));
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> service.createExpressOrder(customer, restaurant, List.of(new OrderItem(meal, 2)), 3, "Nablus")));
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> service.createScheduledOrder(customer, restaurant, List.of(new OrderItem(meal, 2)), 3,
                            "Nablus", LocalDateTime.of(2026, 1, 2, 12, 0))));
        }
        verify(storage, times(3)).insertOrder(any());
        verify(storage, never()).saveOrder(any());
        verifyNoInteractions(observer);
    }

    @Test
    void testInvalidNewIdsRejectBeforeAnyDatabaseAccess() {
        OrderRepository repository = new OrderRepository(false);
        List<Order> before = repository.getAllOrders();
        DatabaseConnection.setConnectionSupplier(() -> { throw new AssertionError("Unexpected database access"); });

        for (Order invalid : Arrays.asList(null, order(0, 2), order(-1, 2))) {
            assertThrows(IllegalArgumentException.class, () -> repository.insertOrder(invalid));
        }

        assertEquals(before, repository.getAllOrders());
    }
}
