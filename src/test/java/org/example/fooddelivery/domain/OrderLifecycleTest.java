package org.example.fooddelivery.domain;

import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.*;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderLifecycleTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime FUTURE = LocalDateTime.of(2026, 1, 2, 0, 0);
    private static final LocalDateTime HISTORICAL = LocalDateTime.of(1900, 1, 1, 0, 0);
    private static final List<OrderStatus> STEPS = List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
            OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED);
    private final User customer = new User("customer", "pass", Role.Customer);
    private final Restaurant restaurant = new Restaurant(1, "Kitchen", true);
    private final List<OrderItem> items = List.of(new OrderItem(new MenuItem(1, "Meal", 20, true), 2));

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
    }

    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
    }

    private Order create(int type) {
        return switch (type) {
            case 0 -> new Order(100, customer, restaurant, items, 40, 3, "Nablus");
            case 1 -> new StandardOrder(100, customer, restaurant, items, 40, 3, "Nablus");
            case 2 -> new ExpressOrder(100, customer, restaurant, items, 40, 3, "Nablus");
            default -> new ScheduledOrder(100, customer, restaurant, items, 40, 3, "Nablus", FUTURE, CLOCK);
        };
    }

    private Order restored(int type, int id, OrderStatus status, boolean paid, Driver driver,
                           double price, LocalDateTime time) {
        return switch (type) {
            case 0 -> Order.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus",
                    driver, price, paid, status);
            case 1 -> StandardOrder.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus",
                    driver, price, paid, status);
            case 2 -> ExpressOrder.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus",
                    driver, price, paid, status);
            default -> ScheduledOrder.restoreFromDatabase(id, customer, restaurant, items, 40, 3, "Nablus",
                    time, driver, price, paid, status);
        };
    }

    private void assertState(Order expected, Order actual) {
        assertEquals(expected.getClass(), actual.getClass());
        assertEquals(expected.getOrderID(), actual.getOrderID());
        assertSame(expected.getCustomer(), actual.getCustomer());
        assertSame(expected.getRestaurant(), actual.getRestaurant());
        assertSame(expected.getDriver(), actual.getDriver());
        assertEquals(expected.getOrderItemList(), actual.getOrderItemList());
        assertEquals(expected.getTotalPrice(), actual.getTotalPrice());
        assertEquals(expected.getFinalPrice(), actual.getFinalPrice());
        assertEquals(expected.getDeliveryDistance(), actual.getDeliveryDistance());
        assertEquals(expected.getDeliveryAddress(), actual.getDeliveryAddress());
        assertEquals(expected.isPaid(), actual.isPaid());
        assertEquals(expected.getOrderStatus(), actual.getOrderStatus());
        if (expected instanceof ScheduledOrder scheduled) {
            assertEquals(scheduled.getScheduledDeliveryTime(), ((ScheduledOrder) actual).getScheduledDeliveryTime());
        }
    }

    @Test void everyTypeSupportsEachLifecycleEdgeThroughSetterAndStateApplication() {
        for (int type = 0; type < 4; type++) {
            Order direct = create(type), applied = create(type);
            for (OrderStatus next : STEPS) {
                direct.setOrderStatus(next);
                Order proposed = applied.copy();
                proposed.setOrderStatus(next);
                applied.applyStateFrom(proposed);
                assertEquals(next, direct.getOrderStatus());
                assertState(direct, applied);
            }
        }
    }

    @Test void pendingCancellationIsAllowedForEveryType() {
        for (int type = 0; type < 4; type++) {
            Order direct = create(type), applied = create(type);
            direct.setOrderStatus(OrderStatus.CANCELLED);
            Order proposed = applied.copy();
            proposed.setOrderStatus(OrderStatus.CANCELLED);
            applied.applyStateFrom(proposed);
            assertEquals(OrderStatus.CANCELLED, direct.getOrderStatus());
            assertState(direct, applied);
        }
    }

    @Test void skippedBackwardAndNullSetterTransitionsLeaveEveryTypeUnchanged() {
        List<OrderStatus[]> forbidden = List.of(
                new OrderStatus[]{OrderStatus.PENDING, OrderStatus.PREPARING},
                new OrderStatus[]{OrderStatus.PENDING, OrderStatus.DELIVERED},
                new OrderStatus[]{OrderStatus.CONFIRMED, OrderStatus.PENDING},
                new OrderStatus[]{OrderStatus.PREPARING, OrderStatus.CONFIRMED},
                new OrderStatus[]{OrderStatus.READY, OrderStatus.DELIVERED},
                new OrderStatus[]{OrderStatus.OUT_FOR_DELIVERY, OrderStatus.READY});
        for (int type = 0; type < 4; type++) {
            for (OrderStatus[] pair : forbidden) {
                Order target = restored(type, 100, pair[0], false, null, 40, HISTORICAL);
                Order before = target.copy();
                assertThrows(IllegalArgumentException.class, () -> target.setOrderStatus(pair[1]));
                assertThrows(IllegalArgumentException.class, () -> target.setOrderStatus(null));
                assertState(before, target);
            }
        }
    }

    @Test void stateApplicationCannotSkipOrReverseStatusWhileChangingOtherFields() {
        for (int type = 0; type < 4; type++) {
            Order target = create(type);
            Order before = target.copy();
            Order skipped = restored(type, 100, OrderStatus.READY, true,
                    new Driver(2, "Replacement", 0, 0), 99, FUTURE.plusDays(1));
            assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(skipped));
            assertState(before, target);
            target.setOrderStatus(OrderStatus.CONFIRMED);
            Order confirmed = target.copy();
            Order backward = restored(type, 100, OrderStatus.PENDING, true, skipped.getDriver(), 99, FUTURE.plusDays(1));
            assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(backward));
            assertState(confirmed, target);
        }
    }

    @Test void paidCancellationCannotBeHiddenByApplyingAnUnpaidSourceOrIntroducedBySource() {
        for (int type = 0; type < 4; type++) {
            Order paid = create(type);
            paid.setPaid(true);
            Order before = paid.copy();
            Order cancelled = restored(type, 100, OrderStatus.CANCELLED, false, null, 99, FUTURE);
            assertThrows(IllegalStateException.class, () -> paid.setOrderStatus(OrderStatus.CANCELLED));
            assertThrows(IllegalStateException.class, () -> paid.applyStateFrom(cancelled));
            assertState(before, paid);
            Order unpaid = create(type);
            Order unpaidBefore = unpaid.copy();
            Order paidCancelled = restored(type, 100, OrderStatus.CANCELLED, true, null, 99, FUTURE);
            assertThrows(IllegalStateException.class, () -> unpaid.applyStateFrom(paidCancelled));
            assertState(unpaidBefore, unpaid);
        }
    }

    @Test void cancellationAfterPendingIsRejectedWithoutMutation() {
        for (OrderStatus current : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            Order target = restored(1, 100, current, false, null, 40, null);
            Order before = target.copy();
            assertThrows(IllegalStateException.class, () -> target.setOrderStatus(OrderStatus.CANCELLED));
            Order source = restored(1, 100, OrderStatus.CANCELLED, false, null, 99, null);
            assertThrows(IllegalStateException.class, () -> target.applyStateFrom(source));
            assertState(before, target);
        }
    }

    @Test void mismatchedIdsAndConcreteTypesAreRejectedBeforeAnyFieldChanges() {
        for (int type = 0; type < 4; type++) {
            Order target = create(type), before = target.copy();
            Order wrongId = restored(type, 101, OrderStatus.CONFIRMED, true,
                    new Driver(2, "Replacement", 0, 0), 99, FUTURE.plusDays(1));
            assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(wrongId));
            assertState(before, target);
            for (int other = 0; other < 4; other++) {
                if (type == other) continue;
                Order wrongType = restored(other, 100, OrderStatus.CONFIRMED, true,
                        wrongId.getDriver(), 99, FUTURE.plusDays(1));
                assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(wrongType));
                assertState(before, target);
            }
            assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(null));
            assertState(before, target);
        }
    }

    @Test void nullSourceStatusIsRejectedBeforeCopyingAnyFields() {
        Order target = new Order(), source = new Order();
        target.setFinalPrice(50);
        target.setPaid(true);
        Driver driver = new Driver(1, "Original", 0, 0);
        target.setDriver(driver);
        assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(source));
        assertEquals(50, target.getFinalPrice());
        assertTrue(target.isPaid());
        assertSame(driver, target.getDriver());
        assertNull(target.getOrderStatus());
    }

    @Test void sameActiveStatusSupportsPricePaymentDriverAndHistoricalScheduledState() {
        for (int type = 0; type < 4; type++) {
            for (OrderStatus status : List.of(OrderStatus.PENDING, OrderStatus.CONFIRMED,
                    OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
                Order target = restored(type, 100, status, false, null, 40, HISTORICAL);
                Order source = target.copy();
                source.setFinalPrice(45.25);
                source.setPaid(true);
                Driver driver = new Driver(2, "Assigned", 0, 0);
                source.setDriver(driver);
                target.setOrderStatus(status);
                target.applyStateFrom(source);
                assertState(source, target);
                assertEquals(status, target.getOrderStatus());
            }
        }
    }

    @Test void terminalOrdersRejectAllMutationsIncludingSameStatusApplications() {
        for (int type = 0; type < 4; type++) {
            for (OrderStatus status : List.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
                Order target = restored(type, 100, status, true, new Driver(1, "Driver", 0, 0), 45, HISTORICAL);
                Order before = target.copy();
                assertThrows(IllegalStateException.class, () -> target.setOrderStatus(OrderStatus.PENDING));
                assertThrows(IllegalStateException.class, () -> target.setOrderStatus(status));
                assertThrows(IllegalStateException.class, () -> target.setFinalPrice(99));
                assertThrows(IllegalStateException.class, () -> target.setPaid(false));
                assertThrows(IllegalStateException.class, () -> target.setDriver(null));
                assertThrows(IllegalStateException.class, () -> target.applyStateFrom(before));
                if (target instanceof ScheduledOrder scheduled) {
                    assertThrows(IllegalStateException.class, () -> scheduled.setScheduledDeliveryTime(FUTURE));
                }
                assertState(before, target);
            }
        }
    }

    @Test void invalidScheduledSourceCannotPartiallyApplyPricePaymentDriverOrStatus() {
        ScheduledOrder target = (ScheduledOrder) create(3);
        Order before = target.copy();
        ScheduledOrder source = (ScheduledOrder) restored(3, 100, OrderStatus.CONFIRMED, true,
                new Driver(2, "Replacement", 0, 0), 99, HISTORICAL);
        assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(source));
        assertState(before, target);
        ScheduledOrder valid = target.copy();
        valid.setScheduledDeliveryTime(FUTURE.plusDays(1));
        valid.setOrderStatus(OrderStatus.CONFIRMED);
        target.applyStateFrom(valid);
        assertState(valid, target);
    }

    @Test void invalidDriverDataInSourceIsRejectedBeforeAnyTargetFieldChanges() {
        Order target = create(3), before = target.copy();
        Order source = target.copy();
        source.setFinalPrice(99);
        source.setPaid(true);
        source.setOrderStatus(OrderStatus.CONFIRMED);
        source.setDriver(mock(Driver.class));
        assertThrows(IllegalArgumentException.class, () -> target.applyStateFrom(source));
        assertState(before, target);
    }

    @Test void restorationAndCopyPreserveEveryTypeStatusPaidFlagAndStoredFieldWithoutDriverOrDatabaseActions() {
        AtomicInteger connections = new AtomicInteger();
        DatabaseConnection.setConnectionSupplier(() -> {
            connections.incrementAndGet();
            throw new AssertionError("Restoration/copy must not access the database");
        });
        Driver driver = spy(new Driver(1, "Stored driver", 2, 5));
        driver.setAvailable(false);
        clearInvocations(driver);
        for (int type = 0; type < 4; type++) {
            for (OrderStatus status : OrderStatus.values()) {
                for (boolean paid : new boolean[]{false, true}) {
                    Order restored = restored(type, 123, status, paid, driver, 37.25, HISTORICAL);
                    assertEquals(status, restored.getOrderStatus());
                    assertEquals(paid, restored.isPaid());
                    assertEquals(37.25, restored.getFinalPrice());
                    assertEquals(123, restored.getOrderID());
                    assertEquals(40, restored.getTotalPrice());
                    assertEquals(3, restored.getDeliveryDistance());
                    assertEquals("Nablus", restored.getDeliveryAddress());
                    assertEquals(items, restored.getOrderItemList());
                    assertSame(customer, restored.getCustomer());
                    assertSame(restaurant, restored.getRestaurant());
                    assertSame(driver, restored.getDriver());
                    assertEquals(create(type).getClass(), restored.getClass());
                    if (restored instanceof ScheduledOrder scheduled) {
                        assertEquals(HISTORICAL, scheduled.getScheduledDeliveryTime());
                    }
                    Order copy = restored.copy();
                    assertNotSame(restored, copy);
                    assertState(restored, copy);
                    assertThrows(UnsupportedOperationException.class, () -> copy.getOrderItemList().clear());
                }
            }
        }
        assertFalse(driver.isAvailable());
        verify(driver, never()).setAvailable(anyBoolean());
        assertEquals(0, connections.get());
    }

    @Test
    void testRestorationRejectsNullStatusForEveryType() {
        for (int type = 0; type < 4; type++) {
            int kind = type;
            assertThrows(IllegalArgumentException.class,
                    () -> restored(kind, 100, null, false, null, 40, HISTORICAL));
        }
    }

    @Test
    void testRestorationRejectsInvalidFinalPriceForEveryType() {
        for (int type = 0; type < 4; type++) {
            int kind = type;
            for (double invalid : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                assertThrows(IllegalArgumentException.class,
                        () -> restored(kind, 100, OrderStatus.DELIVERED, true, null, invalid, HISTORICAL));
            }
        }
    }

    @Test
    void testInvalidRuntimeFinalPricePreservesEveryOrderType() {
        for (int type = 0; type < 4; type++) {
            int kind = type;
            for (double invalid : new double[]{-1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                Order target = create(type), before = target.copy();
                assertThrows(IllegalArgumentException.class, () -> target.setFinalPrice(invalid));
                assertState(before, target);
            }
        }
    }

    @Test
    void testScheduledRestorationRequiresHistoricalDeliveryTime() {
        assertThrows(IllegalArgumentException.class,
                () -> restored(3, 100, OrderStatus.DELIVERED, true, null, 40, null));
    }

    @Test void historicalScheduledCopyRetainsRuntimeClockForFutureRescheduling() {
        ScheduledOrder original = (ScheduledOrder) create(3);
        ScheduledOrder copy = original.copy();
        copy.setScheduledDeliveryTime(FUTURE.plusHours(1));
        assertThrows(IllegalArgumentException.class,
                () -> copy.setScheduledDeliveryTime(LocalDateTime.of(2025, 12, 31, 0, 0)));
        assertEquals(FUTURE, original.getScheduledDeliveryTime());
    }

    @Test void sameStatusServiceRetryDoesNotPersistOrNotifyAgain() {
        OrderRepository repo = spy(new OrderRepository(false));
        Order target = create(1);
        repo.insertOrder(target);
        OrderService service = new OrderService(repo);
        AtomicInteger notifications = new AtomicInteger();
        service.addObserver(o -> notifications.incrementAndGet());
        clearInvocations(repo);
        assertSame(target, service.updateOrderStatus(100, OrderStatus.PENDING));
        verify(repo, never()).saveOrder(any());
        assertEquals(0, notifications.get());
        service.updateOrderStatus(100, OrderStatus.CONFIRMED);
        assertSame(target, service.updateOrderStatus(100, OrderStatus.CONFIRMED));
        verify(repo, times(1)).saveOrder(any());
        assertEquals(1, notifications.get());
    }

    @Test void statusSaveFailureLeavesActiveStateUnchangedAndSendsNoNotification() {
        OrderRepository repo = spy(new OrderRepository(false));
        Order target = create(3), before = target.copy();
        repo.insertOrder(target);
        OrderService service = new OrderService(repo);
        AtomicInteger notifications = new AtomicInteger();
        service.addObserver(o -> notifications.incrementAndGet());
        doThrow(new IllegalStateException("Storage unavailable")).when(repo).saveOrder(any());
        assertThrows(IllegalStateException.class, () -> service.updateOrderStatus(100, OrderStatus.CONFIRMED));
        assertState(before, target);
        assertEquals(0, notifications.get());
    }

    @Test void failedDeliveryAndCancellationRestoreDriverAvailabilityAndDoNotMutateOrder() {
        for (OrderStatus targetStatus : List.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
            OrderRepository repo = spy(new OrderRepository(false));
            DriverRepository drivers = new DriverRepository(false);
            Driver driver = new Driver(30, "Busy", 0, 0);
            driver.setAvailable(false);
            drivers.saveDriver(driver);
            OrderStatus current = targetStatus == OrderStatus.DELIVERED ? OrderStatus.OUT_FOR_DELIVERY : OrderStatus.PENDING;
            Order target = restored(1, 100, current, targetStatus == OrderStatus.DELIVERED, driver, 40, null);
            repo.insertOrder(target);
            Order before = target.copy();
            OrderService service = new OrderService(repo, drivers);
            AtomicInteger notifications = new AtomicInteger();
            service.addObserver(o -> notifications.incrementAndGet());
            doThrow(new IllegalStateException("Storage unavailable")).when(repo).saveOrder(any());
            assertThrows(IllegalStateException.class, () -> service.updateOrderStatus(100, targetStatus));
            assertState(before, target);
            assertFalse(driver.isAvailable());
            assertFalse(drivers.findById(30).isAvailable());
            assertEquals(0, notifications.get());
        }
    }

    @Test void pricingPaymentAndAssignmentStillPersistAtTheCurrentActiveStatus() {
        OrderRepository repo = new OrderRepository(false);
        DriverRepository drivers = new DriverRepository(false);
        restaurant.addMenuItem(items.get(0).getMenuItem());
        ManagerServices manager = new ManagerServices(new RestaurantRepository(false), repo, drivers, new UserRepository(false));
        User managerUser = new User("manager", "pass", Role.Manger);
        Order target = create(1);
        repo.insertOrder(target);
        new OrderService(repo).calculateOrderTotal(100, 3, new NormalPricingStrategy());
        manager.assignDriver(managerUser, 100, new org.example.fooddelivery.service.strategy.NearestDriverStrategy());
        assertEquals(OrderStatus.PENDING, target.getOrderStatus());
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            manager.advanceOrderStatus(managerUser, 100, status);
        }
        assertFalse(target.isPaid());
        new PaymentService(repo).processCashPayment(100, target.getFinalPrice());
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, target.getOrderStatus());
        assertNotNull(target.getDriver());
        assertFalse(drivers.findById(target.getDriver().getDriverID()).isAvailable());
        assertTrue(target.isPaid());
        assertEquals(44.5, target.getFinalPrice());
    }
}