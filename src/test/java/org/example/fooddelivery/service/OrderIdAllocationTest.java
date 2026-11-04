package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.DatabaseConnection;
import org.example.fooddelivery.persistence.OrderRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderIdAllocationTest {
    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    private Order order(int id, int quantity) {
        Restaurant restaurant = new Restaurant(1, "Burger", true);
        restaurant.addMenuItem(new MenuItem(1, "Burger", 20, true));

        return new StandardOrder(
                id, new User("Sara", "pass", Role.Customer), restaurant,
                List.of(new OrderItem(new MenuItem(1, "Burger", 20, true), quantity)),
                quantity * 20, 3, "Nablus");
    }

    @Test
    void testSeededAllocationsReserveIdsWithinEachIsolatedStorage() {
        OrderRepository a = new OrderRepository(false);
        OrderRepository b = new OrderRepository(false);

        assertEquals(2, a.allocateOrderId());
        assertEquals(3, a.allocateOrderId());
        assertEquals(2, b.allocateOrderId());
        assertEquals(3, b.allocateOrderId());
    }

    @Test
    void testGeneratedOrderIdAdvancesPastExplicitExistingId() {
        OrderRepository repository = new OrderRepository(false);
        repository.saveOrder(order(900, 1));

        assertEquals(901, repository.allocateOrderId());
    }

    @Test
    void testOrderIdExhaustionRemainsExplicitOnRetry() {
        OrderRepository repository = new OrderRepository(false);
        repository.saveOrder(order(Integer.MAX_VALUE, 1));

        assertThrows(IllegalStateException.class, repository::allocateOrderId);
        assertThrows(IllegalStateException.class, repository::allocateOrderId);
    }

    @Test
    void mockedJdbcUsesOwnedSequenceSkipsLegacyIdsAndChecksBounds() throws Exception {
        Connection conn = mock(Connection.class);
        PreparedStatement next = mock(PreparedStatement.class);
        PreparedStatement exists = mock(PreparedStatement.class);
        ResultSet values = mock(ResultSet.class);
        ResultSet present = mock(ResultSet.class);

        when(conn.prepareStatement(
                contains("nextval(pg_get_serial_sequence('orders', 'order_id'))")))
                .thenReturn(next);
        when(conn.prepareStatement("SELECT 1 FROM orders WHERE order_id = ?"))
                .thenReturn(exists);
        when(next.executeQuery()).thenReturn(values);
        when(values.next()).thenReturn(true);
        when(values.getLong(1)).thenReturn(10L, 11L, 2147483648L);
        when(exists.executeQuery()).thenReturn(present);
        when(present.next()).thenReturn(true, false);

        DatabaseConnection.setConnectionSupplier(() -> conn);
        OrderRepository repository = new OrderRepository(false);

        assertEquals(11, repository.allocateOrderId());
        assertThrows(IllegalStateException.class, repository::allocateOrderId);
        verify(next, times(3)).executeQuery();
        verify(conn, never()).prepareStatement(contains("setval"));
    }
}