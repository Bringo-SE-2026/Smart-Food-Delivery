package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.example.fooddelivery.service.strategy.*;
import org.junit.jupiter.api.*;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderCalculationBoundaryTest {
    private OrderStorage storage;
    private OrderService service;
    private Restaurant restaurant;
    private User customer;
    private MenuItem meal;

    @BeforeEach void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        storage = mock(OrderStorage.class);
        when(storage.allocateOrderId()).thenReturn(100);
        service = new OrderService(storage);
        customer = new User("boundary-customer", "fixture", Role.Customer);
        restaurant = new Restaurant(1, "Kitchen", true);
        meal = new MenuItem(1, "Meal", 20, true);
        restaurant.addMenuItem(meal);
    }

    @AfterEach void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    @Test void testNullItemEntryIsRejectedBeforeInsertion() {
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder(customer, restaurant, Arrays.asList((OrderItem) null), 3, "Nablus"));
        verify(storage, never()).insertOrder(any());
    }

    @Test void testNegativeItemQuantityIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder(customer, restaurant, List.of(new OrderItem(meal, -1)), 3, "Nablus"));
        verify(storage, never()).allocateOrderId();
    }

    @Test void testUnitPriceBeyondMaximumIsRejectedBeforeCalculation() {
        MenuItem expensive = new MenuItem(1, "Meal", OrderService.MAX_ORDER_TOTAL + 1, true);
        restaurant.getMenu().set(0, expensive);
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder(customer, restaurant, List.of(new OrderItem(expensive, 1)), 3, "Nablus"));
        verify(storage, never()).allocateOrderId();
    }

    @Test void testLiveUnavailableItemRejectsAvailableSnapshot() {
        restaurant.getMenu().set(0, new MenuItem(1, "Meal", 20, false));
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 1)), 3, "Nablus"));
        verify(storage, never()).insertOrder(any());
    }

    @Test void testLiveNameMismatchRejectsSnapshotEvenWhenPriceMatches() {
        restaurant.getMenu().set(0, new MenuItem(1, "Renamed", 20, true));
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 1)), 3, "Nablus"));
    }

    @Test void testNullLiveMenuEntryDoesNotHideFollowingValidItem() {
        restaurant.getMenu().add(0, null);
        Order order = service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 1)), 3, "Nablus");
        assertEquals(24.5, order.getFinalPrice());
        verify(storage).insertOrder(order);
    }

    @Test void testQuantityOverflowHasArithmeticCauseBeforeIdAllocation() {
        MenuItem smallUnit = new MenuItem(1, "Meal", 0.00000001, true);
        restaurant.getMenu().set(0, smallUnit);
        var failure = assertThrows(IllegalArgumentException.class,
                () -> service.createOrder(customer, restaurant,
                        List.of(new OrderItem(smallUnit, Integer.MAX_VALUE), new OrderItem(smallUnit, 1)), 3, "Nablus"));
        assertInstanceOf(ArithmeticException.class, failure.getCause());
        verify(storage, never()).allocateOrderId();
    }

    @Test void testAggregateAmountBeyondMaximumRejectsOtherwiseValidUnitPrice() {
        MenuItem costly = new MenuItem(1, "Meal", OrderService.MAX_ORDER_TOTAL, true);
        restaurant.getMenu().set(0, costly);
        assertThrows(IllegalArgumentException.class,
                () -> service.createOrder(customer, restaurant, List.of(new OrderItem(costly, 2)), 3, "Nablus"));
        verify(storage, never()).allocateOrderId();
    }

    @Test void testCustomPricingCannotPersistInvalidFinalAmount() {
        for (double invalid : new double[]{Double.NaN, -1, OrderService.MAX_ORDER_TOTAL + 1}) {
            PricingStrategy strategy = (subtotal, distance) -> invalid;
            assertThrows(IllegalArgumentException.class,
                    () -> service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 1)), 3, "Nablus", strategy));
        }
        verify(storage, never()).insertOrder(any());
    }

    @Test void testOptionalPricingStrategiesUseDocumentedOrderTypeDefaults() {
        ExpressOrder express = service.createExpressOrder(customer, restaurant, List.of(new OrderItem(meal, 1)), 3, "Nablus", null);
        ScheduledOrder scheduled = service.createScheduledOrder(customer, restaurant, List.of(new OrderItem(meal, 1)), 3,
                "Nablus", LocalDateTime.of(9998, 1, 1, 0, 0), null);
        assertEquals(29.5, express.getFinalPrice());
        assertEquals(24.5, scheduled.getFinalPrice());
    }

    @Test void testRepricingRejectsInvalidRequestedDistanceBeforeSaving() {
        Order order = new Order(100, customer, restaurant, List.of(), 20, 3, "Nablus");
        when(storage.findById(100)).thenReturn(order);
        for (double invalid : new double[]{Double.NaN, 0, -1, 15.1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.calculateOrderTotal(100, invalid, new NormalPricingStrategy()));
        }
        verify(storage, never()).saveOrder(any());
    }

    @Test void testRepricingRejectsInvalidRecordedDistanceWithoutChangingOrder() {
        for (double invalid : new double[]{Double.NaN, 0, -1, 15.1}) {
            Order order = new Order(100, customer, restaurant, List.of(), 20, invalid, "Nablus");
            when(storage.findById(100)).thenReturn(order);
            assertThrows(IllegalArgumentException.class,
                    () -> service.calculateOrderTotal(100, 3, new NormalPricingStrategy()));
            assertEquals(20, order.getFinalPrice());
        }
        verify(storage, never()).saveOrder(any());
    }

    @Test void testNullPricingCannotRepriceActiveOrder() {
        when(storage.findById(100)).thenReturn(
                new Order(100, customer, restaurant, List.of(), 20, 3, "Nablus"));
        assertThrows(IllegalArgumentException.class,
                () -> service.calculateOrderTotal(100, 3, null));
        verify(storage, never()).saveOrder(any());
    }

    @Test void testDurableObserverOnCustomStoragePublishesOnlyAfterSuccessfulInsertion() {
        NotificationRepository inbox = new NotificationRepository(true);
        service.addObserver(null);
        service.addObserver(new CustomerNotifier(inbox));
        doAnswer(call -> {
            assertTrue(inbox.findForRecipient("customer:boundary-customer").isEmpty());
            return null;
        }).when(storage).insertOrder(any());
        service.createOrder(customer, restaurant, List.of(new OrderItem(meal, 1)), 3, "Nablus");
        assertEquals(1, inbox.findForRecipient("customer:boundary-customer").size());
    }

    @Test
    void testRepricingMissingOrderFailsBeforeSaving() {
        NoSuchElementException failure = assertThrows(NoSuchElementException.class,
                () -> service.calculateOrderTotal(100, 3, new NormalPricingStrategy()));

        assertEquals("Order not found with ID: 100", failure.getMessage());
        verify(storage, never()).saveOrder(any());
    }

    @Test
    void testDeliveredOrderRejectsRepricingBeforeSaving() {
        Order delivered = StandardOrder.restoreFromDatabase(100, customer, restaurant,
                List.of(new OrderItem(meal, 1)), 20, 3, "Nablus", null, 24.5,
                true, OrderStatus.DELIVERED);

        assertRepricingRejected(delivered);
    }

    @Test
    void testPaidOrderOutForDeliveryRejectsRepricingBeforeSaving() {
        Order paid = StandardOrder.restoreFromDatabase(100, customer, restaurant,
                List.of(new OrderItem(meal, 1)), 20, 3, "Nablus", null, 24.5,
                true, OrderStatus.OUT_FOR_DELIVERY);

        assertRepricingRejected(paid);
    }

    private void assertRepricingRejected(Order order) {
        when(storage.findById(100)).thenReturn(order);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.calculateOrderTotal(100, 3, new NormalPricingStrategy()));

        assertEquals("Delivered, cancelled, or paid orders cannot be modified.", failure.getMessage());
        assertEquals(24.5, order.getFinalPrice());
        verify(storage, never()).saveOrder(any());
    }
}