package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderChronologyTest {
    private static final LocalDateTime OLD = LocalDateTime.of(2020, 1, 1, 9, 0);
    private static final LocalDateTime MIDDLE = OLD.plusDays(1);
    private static final LocalDateTime NEW = OLD.plusDays(2);
    private static final LocalDateTime SCHEDULED = LocalDateTime.of(1900, 1, 1, 0, 0);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final User customer = new User("chronology", "pass", Role.Customer);
    private final User manager = new User("manager", "pass", Role.Manger);
    private final Restaurant restaurant = new Restaurant(1, "Kitchen", true, "Food", 32.2211, 35.2544);
    private final List<OrderItem> items = List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 2));
    private OrderRepository orders;
    private DriverRepository drivers;
    private RestaurantRepository restaurants;

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        NotificationRepository.resetSharedStorage();
        orders = new OrderRepository(false, new NotificationOutbox(CLOCK, () -> false));
        drivers = new DriverRepository(false);
        restaurants = new RestaurantRepository(false);
        customer.setAddress("Nablus");
        restaurant.addMenuItem(items.get(0).getMenuItem());
    }
    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
        NotificationRepository.resetSharedStorage();
    }

    private Order restored(int type, int id, OrderStatus status, LocalDateTime createdAt) {
        return switch (type) {
            case 0 -> Order.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus",
                    null, 44.5, false, status, createdAt);
            case 1 -> StandardOrder.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus",
                    null, 44.5, false, status, createdAt);
            case 2 -> ExpressOrder.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus",
                    null, 49.5, false, status, createdAt);
            default -> ScheduledOrder.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus", SCHEDULED,
                    null, 44.5, false, status, createdAt);
        };
    }
    private static List<Integer> ids(List<Order> list) { return list.stream().map(Order::getOrderID).toList(); }
    private void addDisagreeingIdsAndDates() {
        orders.saveOrder(restored(1, 900, OrderStatus.PENDING, OLD));
        orders.saveOrder(restored(1, 2, OrderStatus.PENDING, NEW));
        orders.saveOrder(restored(1, 800, OrderStatus.PENDING, MIDDLE));
        orders.saveOrder(restored(1, 3, OrderStatus.PENDING, NEW));
        orders.saveOrder(restored(1, 400, OrderStatus.PENDING, null));
        orders.saveOrder(restored(1, 1000, OrderStatus.PENDING, null));
    }

    @Test void repositoriesAndCustomerManagerListingsUseDatesThenDescendingIdWithNullsLast() {
        addDisagreeingIdsAndDates();
        CustomerServices customers = new CustomerServices(restaurants, orders, new UserRepository(false), drivers);
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        assertEquals(List.of(3, 2, 800, 900, 1000, 400, 1), ids(orders.getAllOrders()));
        assertEquals(List.of(3, 2, 800, 900, 1000, 400), ids(orders.findOrdersByCustomer("CHRONOLOGY")));
        assertEquals(List.of(3, 2, 800, 900, 1000, 400), ids(customers.list(customer)));
        assertEquals(List.of(3, 2, 800, 900, 1000, 400, 1), ids(managers.listAllOrders(manager)));
        assertNull(orders.findById(1).getCreatedAt(), "The undated seeded order must not be assigned today's date");
    }

    @Test void limitedRecentAndFilteredListingsAreOrderedBeforeLimiting() {
        for (int i = 0; i < 12; i++) {
            orders.saveOrder(restored(1, 1000 - i, i % 2 == 0 ? OrderStatus.PENDING : OrderStatus.DELIVERED,
                    OLD.plusDays(i)));
        }
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        CustomerServices customers =new CustomerServices(restaurants, orders, new UserRepository(false), drivers);
        assertEquals(List.of(989, 990, 991, 992, 993, 994, 995, 996),
                ids(managers.listAllOrders(manager).stream().limit(8).toList()));
        assertEquals(List.of(990, 992, 994), ids(customers.list(customer).stream()
                .filter(o -> o.getOrderStatus() == OrderStatus.PENDING).limit(3).toList()));
    }

    @Test void restorationAndCopyPreserveKnownAndUnknownTimeForEveryTypeAndStatus() {
        try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            time.when(LocalDateTime::now).thenThrow(new AssertionError("Historical restoration/copy must not invent now"));
            for (int type = 0; type < 4; type++) {
                for (OrderStatus status : OrderStatus.values()) {
                    for (LocalDateTime createdAt : Arrays.asList(OLD, null)) {
                        Order original = restored(type, 100, status, createdAt);
                        Order copy = original.copy();
                        assertNotSame(original, copy);
                        assertEquals(original.getClass(), copy.getClass());
                        assertEquals(createdAt, original.getCreatedAt());
                        assertEquals(createdAt, copy.getCreatedAt());
                        assertEquals(status, copy.getOrderStatus());
                        assertEquals(original.getFinalPrice(), copy.getFinalPrice());
                        if (copy instanceof ScheduledOrder scheduled) assertEquals(SCHEDULED, scheduled.getScheduledDeliveryTime());
                    }
                }
            }
        }
    }

    @Test void newConstructionCapturesControlledTimeOnceAtPostgresMicrosecondPrecision() {
        LocalDateTime precise = NEW.withNano(123456789);
        try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            time.when(LocalDateTime::now).thenReturn(precise);
            List<Order> fresh = List.of(new Order(10, customer, restaurant, items, 40, 3, "Nablus"),
                    new StandardOrder(11, customer, restaurant, items, 40, 3, "Nablus"),
                    new ExpressOrder(12, customer, restaurant, items, 40, 3, "Nablus"),
                    new ScheduledOrder(13, customer, restaurant, items, 40, 3, "Nablus",
                            LocalDateTime.of(2026, 1, 2, 0, 0), CLOCK));
            time.when(LocalDateTime::now).thenThrow(new AssertionError("copy must preserve creation time"));
            for (Order order : fresh) {
                assertEquals(precise.truncatedTo(ChronoUnit.MICROS), order.getCreatedAt());
                assertEquals(order.getCreatedAt(), order.copy().getCreatedAt());
            }
        }
    }

    @Test void oldRestorationOverloadsRetainUnknownTimeRatherThanNow() {
        try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            time.when(LocalDateTime::now).thenThrow(new AssertionError("Legacy time is unknown"));
            List<Order> legacy = List.of(
                    Order.restoreFromDatabase(100, customer, restaurant, items, 40, 3, "Nablus", null, 44.5, false, OrderStatus.READY),
                    StandardOrder.restoreFromDatabase(101, customer, restaurant, items, 40, 3, "Nablus", null, 44.5, false, OrderStatus.READY),
                    ExpressOrder.restoreFromDatabase(102, customer, restaurant, items, 40, 3, "Nablus", null, 49.5, false, OrderStatus.READY),
                    ScheduledOrder.restoreFromDatabase(103, customer, restaurant, items, 40, 3, "Nablus", SCHEDULED),
                    ScheduledOrder.restoreFromDatabase(104, customer, restaurant, items, 40, 3, "Nablus", SCHEDULED,
                            null, 44.5, false, OrderStatus.DELIVERED));
            for (Order order : legacy) {
                assertNull(order.getCreatedAt());
                assertNull(order.copy().getCreatedAt());
            }
            assertNull(new Order().getCreatedAt());
        }
    }

    @Test void lifecyclePricingPaymentAssignmentDeliveryAndCancellationKeepOriginalTime() {
        Order target = restored(1, 100, OrderStatus.PENDING, OLD);
        orders.saveOrder(target);
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        managers.applyDynamicPricing(manager, 100, 3, new NormalPricingStrategy());
        assertEquals(OLD, target.getCreatedAt());
        managers.assignDriver(manager, 100, new NearestDriverStrategy());
        assertEquals(OLD, target.getCreatedAt());
        for (OrderStatus next : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING, OrderStatus.READY,
                OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            managers.advanceOrderStatus(manager, 100, next);
            assertEquals(OLD, target.getCreatedAt());
            assertEquals(OLD, orders.findById(100).getCreatedAt());
            if (next == OrderStatus.OUT_FOR_DELIVERY) {
                assertFalse(target.isPaid());
                managers.recordCashPayment(manager, 100, target.getFinalPrice());
                assertEquals(OLD, target.getCreatedAt());
            }
        }
        Order pending = restored(3, 101, OrderStatus.PENDING, MIDDLE);
        orders.saveOrder(pending);
        managers.assignDriver(manager, 101, new NearestDriverStrategy());
        managers.cancelOrder(manager, 101);
        assertEquals(MIDDLE, pending.getCreatedAt());
        assertEquals(MIDDLE, pending.copy().getCreatedAt());
        assertEquals(SCHEDULED, ((ScheduledOrder) pending).getScheduledDeliveryTime());
    }

    @Test void incomingUpdateCannotReplaceKnownOrNullOriginalMetadata() {
        for (LocalDateTime original : Arrays.asList(OLD, null)) {
            for (int type = 0; type < 4; type++) {
                int id = 100 + type + (original == null ? 10 : 0);
                Order target = restored(type, id, OrderStatus.PENDING, original);
                orders.saveOrder(target);
                Order changed = restored(type, id, OrderStatus.CONFIRMED, NEW);
                changed.setFinalPrice(55);
                orders.saveOrder(changed);
                assertEquals(original, target.getCreatedAt());
                assertEquals(original, orders.findById(id).getCreatedAt());
                assertEquals(55, orders.findById(id).getFinalPrice());
            }

        }
    }

    // JDBC mocks verify SQL and JDBC types, not PostgreSQL execution or actual timezone settings.
    private class Rows {
        final Connection connection = mock(Connection.class);
        final PreparedStatement select = mock(PreparedStatement.class), itemSelect = mock(PreparedStatement.class);
        final ResultSet row = mock(ResultSet.class), emptyItems = mock(ResultSet.class);
        final int[] ids = {900, 2, 800, 3, 400, 1000};
        final LocalDateTime[] dates = {OLD, NEW, MIDDLE, NEW, null, null};
        final AtomicInteger index = new AtomicInteger(-1);
        Rows(String type) throws Exception {
            when(connection.getAutoCommit()).thenReturn(true);
            when(connection.prepareStatement(anyString())).thenAnswer(inv ->
                    ((String) inv.getArgument(0)).contains("FROM order_items") ? itemSelect : select);
            when(select.executeQuery()).thenReturn(row);
            when(itemSelect.executeQuery()).thenReturn(emptyItems);
            when(row.next()).thenAnswer(inv -> index.incrementAndGet() < ids.length);
            when(row.getInt("order_id")).thenAnswer(inv -> ids[index.get()]);
            when(row.getInt("restaurant_id")).thenReturn(1);
            when(row.getString("customer_username")).thenReturn(customer.getUsername());
            when(row.getString("r_name")).thenReturn("Kitchen");
            when(row.getString("order_type")).thenReturn(type);
            when(row.getString("order_status")).thenReturn("DELIVERED");
            when(row.getDouble("total_price")).thenReturn(40.0);
            when(row.getDouble("final_price")).thenReturn(44.5);
            when(row.getDouble("delivery_distance")).thenReturn(3.0);
            when(row.getString("delivery_address")).thenReturn("Nablus");
            when(row.getTimestamp("scheduled_delivery_time")).thenReturn(Timestamp.valueOf(SCHEDULED));
            when(row.getObject("created_at", LocalDateTime.class)).thenAnswer(inv -> dates[index.get()]);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
        void rewind() { index.set(-1); }
    }

    @Test void mockedJdbcBothReadPathsMapLocalDateTimeAndApplyIdenticalNullLastOrderingForEverySubtype() throws Exception {
        CustomerServices customers = new CustomerServices(restaurants, orders, new UserRepository(false), drivers);
        ManagerServices managers = new ManagerServices(restaurants, orders, drivers, new UserRepository(false));
        for (String type : List.of("STANDARD", "EXPRESS", "SCHEDULED")) {
            Rows rows = new Rows(type);
            List<Order> managed = managers.listAllOrders(manager);
            assertEquals(List.of(3, 2, 800, 900, 1000, 400), ids(managed));
            assertEquals(NEW, managed.get(0).getCreatedAt());
            assertEquals(OLD, managed.get(3).getCreatedAt());
            assertNull(managed.get(4).getCreatedAt());
            assertEquals(switch (type) {
                case "EXPRESS" -> ExpressOrder.class;
                case "SCHEDULED" -> ScheduledOrder.class;
                default -> StandardOrder.class;
            }, managed.get(0).getClass());
            for (Order order : managed) assertEquals(order.getCreatedAt(), order.copy().getCreatedAt());
            rows.rewind();
            assertEquals(List.of(3, 2, 800, 900, 1000, 400), ids(customers.list(customer)));
            rows.rewind();
            assertEquals(List.of(3, 2, 800, 900, 1000, 400), ids(orders.findOrdersByCustomer(customer.getUsername())));
            verify(rows.row, times(18)).getObject("created_at", LocalDateTime.class);
            verify(rows.row, never()).getTimestamp("created_at");
            verify(rows.connection, times(3)).prepareStatement(contains("ORDER BY o.created_at DESC NULLS LAST, o.order_id DESC"));
            verify(rows.connection, times(3)).prepareStatement(contains("o.created_at"));
            verify(rows.select, never()).executeUpdate();
        }
    }

    @Test
    void mockedJdbcInsertBindsCreationTimeExplicitlyAndUpsertNeverUpdatesIt() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement write = mock(PreparedStatement.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement(anyString())).thenReturn(write);
        when(write.executeUpdate()).thenReturn(1);
        DatabaseConnection.setConnectionSupplier(() -> connection);

        for (LocalDateTime original : Arrays.asList(OLD, null)) {
            for (int type = 0; type < 4; type++) {
                clearInvocations(connection, write);
                int id = 100 + type + (original == null ? 10 : 0);
                Order order = restored(type, id, OrderStatus.PENDING, original);
                orders.insertOrder(order);

                Order update = order.copy();
                update.setFinalPrice(55);
                update.setPaid(true);
                update.setOrderStatus(OrderStatus.CONFIRMED);
                orders.saveOrder(update);

                if (original == null) {
                    verify(write, times(2)).setNull(13, Types.TIMESTAMP);
                } else {
                    verify(write, times(2)).setObject(13, original, Types.TIMESTAMP);
                }

                ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
                verify(connection, atLeastOnce()).prepareStatement(sql.capture());
                List<String> orderSql = sql.getAllValues().stream()
                        .filter(s -> s.startsWith("INSERT INTO orders")).toList();

                assertEquals(2, orderSql.size());
                assertTrue(orderSql.get(0).contains("scheduled_delivery_time, created_at)"));
                assertFalse(orderSql.get(0).contains("ON CONFLICT"),
                        "New insertion must remain strict");

                String updateClause = orderSql.get(1).split("DO UPDATE SET ")[1];
                assertFalse(updateClause.contains("created_at"));
                assertFalse(orderSql.get(0).contains("CURRENT_TIMESTAMP"),
                        "Unknown timestamps must be stored as NULL");
                assertEquals(original, orders.findById(id).getCreatedAt());
                verify(connection, times(2)).commit();
            }
        }
    }
}
