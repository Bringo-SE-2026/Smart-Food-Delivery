package org.example.fooddelivery.domain;

import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class OrderValueContractTest {
    private Order stored(int id, double subtotal, double price, double distance, String address,
                         boolean paid, OrderStatus status) {
        return Order.restoreFromDatabase(id, null, null, List.of(), subtotal, distance, address,
                null, price, paid, status);
    }

    @Test void testEqualRestoredValuesHaveEqualHashCodes() {
        Order order = stored(1, 20, 25, 3, "Nablus", false, OrderStatus.PENDING);
        Order copy = order.copy();
        assertEquals(order, order);
        assertEquals(order, copy);
        assertEquals(order.hashCode(), copy.hashCode());
    }

    @Test void testEqualityRejectsNullAndDifferentConcreteTypes() {
        Order order = stored(1, 20, 25, 3, "Nablus", false, OrderStatus.PENDING);
        assertNotEquals(order, null);
        assertNotEquals(order, "not an order");
        assertNotEquals(order, new StandardOrder(1, null, null, List.of(), 20, 3, "Nablus"));
    }

    @Test void testEachPersistedEqualityFieldParticipatesInComparison() {
        Order original = stored(1, 20, 25, 3, "Nablus", false, OrderStatus.PENDING);
        List<Order> different = List.of(
                stored(2, 20, 25, 3, "Nablus", false, OrderStatus.PENDING),
                stored(1, 21, 25, 3, "Nablus", false, OrderStatus.PENDING),
                stored(1, 20, 26, 3, "Nablus", false, OrderStatus.PENDING),
                stored(1, 20, 25, 4, "Nablus", false, OrderStatus.PENDING),
                stored(1, 20, 25, 3, "Other", false, OrderStatus.PENDING),
                stored(1, 20, 25, 3, "Nablus", true, OrderStatus.PENDING),
                stored(1, 20, 25, 3, "Nablus", false, OrderStatus.CONFIRMED));
        for (Order candidate : different) {
            assertNotEquals(original, candidate);
            assertNotEquals(candidate, original);
        }
    }

    @Test void testUnsetAndNullItemCollectionsHaveSafeReadAccess() {
        Order unset = new Order();
        Order explicitNull = new Order(1, null, null, null, 0, 0, null);
        assertEquals(0, unset.getTotalItemQuantity());
        assertEquals(0, explicitNull.getTotalItemQuantity());
        assertNull(explicitNull.getOrderItemList());
        Order sparse = new Order(2, null, null,
                Arrays.asList(null, new OrderItem(new MenuItem(1, "Meal", 10, true), 2)), 20, 1, "Nablus");
        assertEquals(2, sparse.getTotalItemQuantity());
    }

    @Test void testUninitializedOrderCannotStartRuntimeLifecycle() {
        Order order = new Order();
        assertThrows(IllegalArgumentException.class, () -> order.setOrderStatus(OrderStatus.CONFIRMED));
        assertNull(order.getOrderStatus());
    }

    @Test void testNonpositiveAndNonfiniteRecordedDistanceHasNoDisplayFee() {
        for (double distance : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            Order order = new Order(1, null, null, List.of(), 20, distance, "Nablus");
            assertEquals(0, order.getBaseDeliveryFee());
            assertEquals(0, order.getDeliveryCharge());
        }
    }

    @Test void testSubtotalConstructorRejectsNegativeOrNonfiniteValues() {
        for (double price : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Order(1, null, null, List.of(), price, 3, "Nablus"));
        }
    }

    @Test void testScheduledEqualityIncludesTimeAndBaseValues() {
        LocalDateTime time = LocalDateTime.of(2020, 1, 1, 12, 0);
        ScheduledOrder a = ScheduledOrder.restoreFromDatabase(1, null, null, List.of(), 20, 3, "Nablus", time);
        ScheduledOrder equal = a.copy();
        ScheduledOrder later = ScheduledOrder.restoreFromDatabase(1, null, null, List.of(), 20, 3, "Nablus", time.plusHours(1));
        ScheduledOrder differentId = ScheduledOrder.restoreFromDatabase(2, null, null, List.of(), 20, 3, "Nablus", time);
        assertEquals(a, equal);
        assertEquals(a.hashCode(), equal.hashCode());
        assertNotEquals(a, later);
        assertNotEquals(a, differentId);
    }

    @Test void testScheduledTimeAtClockBoundaryIsRejected() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        LocalDateTime now = LocalDateTime.now(clock);
        assertThrows(IllegalArgumentException.class,
                () -> new ScheduledOrder(1, null, null, List.of(), 20, 3, "Nablus", now, clock));
        assertThrows(IllegalArgumentException.class,
                () -> new ScheduledOrder(1, null, null, List.of(), 20, 3, "Nablus", null, clock));
    }

    @Test void testNullClockUsesNormalClockAndChangedFutureScheduleCanApply() {
        LocalDateTime distantFuture = LocalDateTime.of(9998, 1, 1, 0, 0);
        ScheduledOrder target = new ScheduledOrder(1, null, null, List.of(), 20, 3, "Nablus", distantFuture, null);
        ScheduledOrder changed = target.copy();
        changed.setScheduledDeliveryTime(distantFuture.plusDays(1));
        target.applyStateFrom(changed);
        assertEquals(distantFuture.plusDays(1), target.getScheduledDeliveryTime());
        assertThrows(IllegalArgumentException.class, () -> target.setScheduledDeliveryTime(null));
    }
}
