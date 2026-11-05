package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.*;
import org.example.fooddelivery.service.observer.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AtomicDriverReleaseTest {
    private final User customer = new User("OutboxCustomer", "pass", Role.Customer);
    private final User manager = new User("manager", "pass", Role.Manger);
    private OrderRepository orders;
    private DriverRepository drivers;
    private RestaurantRepository restaurants;
    private OrderService service;
    private NotificationRepository inbox;

    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        orders = spy(new OrderRepository(false));
        drivers = spy(new DriverRepository(false));
        restaurants = new RestaurantRepository(false);
        inbox = new NotificationRepository(true);
        service = new OrderService(orders, drivers);
        service.addObserver(new CustomerNotifier(inbox));
    }

    @AfterEach
    void cleanup() { DatabaseConnection.resetConnectionState(); }

    private Order create(int kind) {
        Restaurant restaurant = restaurants.findById(1);
        return service.createOrder(customer, restaurant,
                List.of(new OrderItem(restaurant.getMenu().get(0), 2)), 3, "Nablus");
    }

    private List<Notification> messages() { return inbox.findForRecipient("customer:outboxcustomer"); }

    private class OrderJdbc {
        final Connection conn = mock(Connection.class);
        final PreparedStatement order = mock(PreparedStatement.class), items = mock(PreparedStatement.class);
        final PreparedStatement driver = mock(PreparedStatement.class), intent = mock(PreparedStatement.class);
        OrderJdbc() throws Exception {
            doNothing().when(orders).syncFromDatabase();
            doNothing().when(drivers).syncFromDatabase();
            when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
                String sql = inv.getArgument(0);
                if (sql.startsWith("INSERT INTO notification_outbox")) return intent;
                if (sql.startsWith("INSERT INTO orders")) return order;
                if (sql.startsWith("INSERT INTO drivers")) return driver;
                if (sql.contains("order_items")) return items;
                throw new AssertionError("Unexpected SQL: " + sql);
            });
            when(intent.executeUpdate()).thenReturn(1);
            when(order.executeUpdate()).thenReturn(1);
            when(driver.executeUpdate()).thenReturn(1);
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }
    }

    @Test
    void testCancellationReleaseLocksDriverThenSavesOrderAndIntentsBeforePublishing() throws Exception {
        // Arrange
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        Order target = create(0);
        managers.assignDriver(manager, target.getOrderID(), new NearestDriverStrategy());
        Driver assigned = target.getDriver();
        OrderObserver observer = mock(OrderObserver.class);
        service.addObserver(observer);
        int messageCount = messages().size();
        OrderJdbc jdbc = new OrderJdbc();
        doAnswer(call -> {
            assertEquals(OrderStatus.PENDING, target.getOrderStatus());
            assertFalse(assigned.isAvailable());
            assertFalse(drivers.findById(assigned.getDriverID()).isAvailable());
            assertEquals(messageCount, messages().size());
            verifyNoInteractions(observer);
            return null;
        }).when(jdbc.conn).commit();

        // Act
        assertSame(target, service.cancelOrder(target.getOrderID()));

        // Assert
        InOrder transaction = inOrder(jdbc.driver, jdbc.order, jdbc.intent, jdbc.conn, observer);
        transaction.verify(jdbc.driver).executeUpdate();
        transaction.verify(jdbc.order).executeUpdate();
        transaction.verify(jdbc.intent, times(4)).executeUpdate();
        transaction.verify(jdbc.conn).commit();
        transaction.verify(observer).update(target);
        assertEquals(OrderStatus.CANCELLED, target.getOrderStatus());
        assertTrue(assigned.isAvailable());
        assertTrue(drivers.findById(assigned.getDriverID()).isAvailable());
        assertEquals(messageCount, messages().size());
        verify(jdbc.conn, never()).prepareStatement(startsWith("INSERT INTO notifications "));
    }

    @Test
    void testDriverWriteFailureRejectsReleaseBeforeOrderWriteOrObserverCallbacks() throws Exception {
        // Arrange
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        Order target = create(0);
        managers.assignDriver(manager, target.getOrderID(), new NearestDriverStrategy());
        Driver assigned = target.getDriver();
        OrderObserver observer = mock(OrderObserver.class);
        service.addObserver(observer);
        OrderJdbc jdbc = new OrderJdbc();
        SQLException cause = new SQLException("Driver unavailable");
        when(jdbc.driver.executeUpdate()).thenThrow(cause);

        // Act
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.cancelOrder(target.getOrderID()));

        // Assert
        assertSame(cause, failure.getCause());
        verify(jdbc.order, never()).executeUpdate();
        verify(jdbc.conn).rollback();
        verify(jdbc.conn, never()).commit();
        verifyNoInteractions(observer);
        assertEquals(OrderStatus.PENDING, target.getOrderStatus());
        assertSame(assigned, target.getDriver());
        assertFalse(assigned.isAvailable());
        assertFalse(drivers.findById(assigned.getDriverID()).isAvailable());
    }
}
