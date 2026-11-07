package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class OrderIdRegressionTest {
    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        OrderRepository.resetSharedStorage();
    }
    @AfterEach void cleanup() { DatabaseConnection.resetConnectionState(); }
    private Order order(int id, int quantity) {
        return new StandardOrder(id, new User("Sara", "pass", Role.Customer), restaurant(),
                items(quantity), quantity * 20, 3, "Nablus");
    }
    private Restaurant restaurant() {
        Restaurant r = new Restaurant(1, "Burger", true);
        r.addMenuItem(new MenuItem(1, "Burger", 20, true));
        return r;
    }
    private List<OrderItem> items(int quantity) {
        return List.of(new OrderItem(new MenuItem(1, "Burger", 20, true), quantity));
    }
    private Order create(OrderRepository repo, int type) {
        OrderService service = new OrderService(repo);
        User user = new User("Sara", "pass", Role.Customer);
        return switch (type % 3) {
            case 0 -> service.createOrder(user, restaurant(), items(1), 3, "Nablus");
            case 1 -> service.createExpressOrder(user, restaurant(), items(1), 3, "Nablus");
            default -> service.createScheduledOrder(user, restaurant(), items(1), 3, "Nablus", LocalDateTime.now().plusDays(1));
        };
    }
    @Test void allTypesHaveUniquePositiveIds() {
        OrderRepository repo = new OrderRepository(false);
        Set<Integer> ids = new HashSet<>();
        for (int i = 0; i < 90; i++) {
            int id = create(repo, i).getOrderID();
            assertTrue(id > 1);
            assertTrue(ids.add(id));
        }
    }
    @Test void concurrentCreationAcrossSharedRepositories() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 150; i++) {
                int type = i;
                tasks.add(() -> create(new OrderRepository(), type).getOrderID());
            }
            Set<Integer> ids = new HashSet<>();
            for (Future<Integer> future : pool.invokeAll(tasks)) {
                int id = future.get(10, TimeUnit.SECONDS);
                assertTrue(id > 1);
                assertTrue(ids.add(id));
            }
            assertEquals(151, new OrderRepository().getAllOrders().size());
        } finally { pool.shutdownNow(); }
    }
    @Test
    void testSeededAllocationsReserveIdsWithinEachIsolatedStorage() {
        OrderRepository a = new OrderRepository(false), b = new OrderRepository(false);

        assertEquals(2, a.allocateOrderId());
        assertEquals(3, a.allocateOrderId());
        assertEquals(2, b.allocateOrderId());
        assertEquals(3, b.allocateOrderId());
    }

    @Test
    void testGeneratedOrderIdAdvancesPastExplicitExistingId() {
        OrderRepository a = new OrderRepository(false), b = new OrderRepository(false);
        a.insertOrder(order(900, 1));

        assertEquals(901, a.allocateOrderId());
    }

    @Test
    void testOrderIdExhaustionRemainsExplicitOnRetry() {
        OrderRepository a = new OrderRepository(false), b = new OrderRepository(false);
        a.insertOrder(order(Integer.MAX_VALUE, 1));

        assertThrows(IllegalStateException.class, a::allocateOrderId);
        assertThrows(IllegalStateException.class, a::allocateOrderId);
    }

    @Test
    void testExplicitOrderInsertionRejectsNonpositiveId() {
        OrderRepository a = new OrderRepository(false), b = new OrderRepository(false);

        assertThrows(IllegalArgumentException.class, () -> b.insertOrder(order(0, 1)));
    }
    @Test
    void testDuplicateOrderInsertionPreservesOriginalAndItsItems() {
        OrderRepository repo = new OrderRepository(false);
        Order original = order(20, 2);
        repo.insertOrder(original);

        assertThrows(IllegalStateException.class, () -> repo.insertOrder(order(20, 8)));
        assertSame(original, repo.findById(20));
        assertEquals(2, original.getOrderItemList().get(0).getQuantity());
    }

    @Test
    void testExistingOrderUpdatePreservesPaymentPriceAndStatus() {
        OrderRepository repo = new OrderRepository(false);
        Order original = order(20, 2);
        repo.insertOrder(original);

        Order updated = original.copy();
        updated.setFinalPrice(55);
        updated.setPaid(true);
        updated.setOrderStatus(OrderStatus.CONFIRMED);
        repo.saveOrder(updated);
        assertEquals(55, repo.findById(20).getFinalPrice());
        assertTrue(repo.findById(20).isPaid());
        assertEquals(OrderStatus.CONFIRMED, repo.findById(20).getOrderStatus());
    }
    @Test void duplicateCreationDoesNotNotifyOrReplaceSeededItems() {
        OrderRepository repo = new OrderRepository(false) {
            @Override public int allocateOrderId() { return 1; }
        };
        OrderService service = new OrderService(repo);
        java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
        service.addObserver(o -> notifications.incrementAndGet());
        assertThrows(IllegalStateException.class, () -> service.createOrder(
                new User("Sara", "pass", Role.Customer), restaurant(), items(9), 3, "Nablus"));
        assertEquals(0, notifications.get());
        assertEquals(3, repo.findById(1).getOrderItemList().get(0).getQuantity());
    }
    @Test void mockedJdbcUsesOwnedSequenceSkipsLegacyIdsAndChecksBounds() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement next = mock(PreparedStatement.class), exists = mock(PreparedStatement.class);
        ResultSet values = mock(ResultSet.class), present = mock(ResultSet.class);
        when(conn.prepareStatement(contains("nextval(pg_get_serial_sequence('orders', 'order_id'))"))).thenReturn(next);
        when(conn.prepareStatement("SELECT 1 FROM orders WHERE order_id = ?")).thenReturn(exists);
        when(next.executeQuery()).thenReturn(values);
        when(values.next()).thenReturn(true);
        when(values.getLong(1)).thenReturn(10L, 11L, 2147483648L);
        when(exists.executeQuery()).thenReturn(present);
        when(present.next()).thenReturn(true, false);
        DatabaseConnection.setConnectionSupplier(() -> conn);
        OrderRepository repo = new OrderRepository(false);
        assertEquals(11, repo.allocateOrderId());
        assertThrows(IllegalStateException.class, repo::allocateOrderId);
        verify(next, times(3)).executeQuery();
        verify(conn, never()).prepareStatement(contains("setval"));
    }

    @Test
    void mockedJdbcDuplicateInsertRollsBackBeforeTouchingItems() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement insert = mock(PreparedStatement.class);

        when(conn.prepareStatement(anyString())).thenReturn(insert);
        when(insert.executeUpdate())
                .thenThrow(new SQLException("duplicate key", "23505"));

        DatabaseConnection.setConnectionSupplier(() -> conn);
        OrderRepository repo = new OrderRepository(false);

        assertThrows(IllegalStateException.class,
                () -> repo.insertOrder(order(1, 9)));

        verify(conn).rollback();
        verify(conn, never()).commit();
        verify(conn, never()).prepareStatement(contains("DELETE FROM order_items"));
        verify(conn, never()).prepareStatement(contains("ON CONFLICT"));
        assertNull(repo.findById(1));
    }
}