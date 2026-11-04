package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.domain.StandardOrder;
import org.example.fooddelivery.persistence.OrderStorage;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderStatusRetryTest {
    private OrderStorage storage;
    private OrderObserver observer;
    private OrderService service;
    private Driver driver;
    private static final LocalDateTime CREATED = LocalDateTime.of(2020, 1, 1, 12, 0);

    @BeforeEach
    void setUp() {
        storage = mock(OrderStorage.class);
        observer = mock(OrderObserver.class);
        service = new OrderService(storage);
        service.addObserver(observer);
        driver = new Driver(4, "Assigned", 2, 5);
        driver.setAvailable(false);
    }

    private Order stored(OrderStatus status, boolean paid) {
        Order order = StandardOrder.restoreFromDatabase(100, null, null, List.of(),
                50, 3, "Nablus", driver, 55, paid, status, CREATED);
        when(storage.findById(100)).thenReturn(order);
        return order;
    }

    @Test
    void testSameActiveStatusRetryDoesNotSaveNotifyOrReleaseDriver() {
        for (OrderStatus status : List.of(OrderStatus.PENDING, OrderStatus.CONFIRMED,
                OrderStatus.PREPARING, OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY)) {
            Order order = stored(status, false);

            assertSame(order, service.updateOrderStatus(100, status));

            assertEquals(status, order.getOrderStatus());
            assertFalse(order.isPaid());
            assertEquals(55, order.getFinalPrice());
            assertEquals(CREATED, order.getCreatedAt());
            assertSame(driver, order.getDriver());
            assertFalse(driver.isAvailable());
        }
        verify(storage, never()).saveOrder(any());
        verifyNoInteractions(observer);
    }

    @Test
    void testSameTerminalStatusRemainsRejectedWithoutPersistenceOrNotification() {
        for (OrderStatus status : List.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
            Order order = stored(status, true);

            assertThrows(IllegalStateException.class, () -> service.updateOrderStatus(100, status));

            assertEquals(status, order.getOrderStatus());
            assertTrue(order.isPaid());
            assertEquals(CREATED, order.getCreatedAt());
            assertFalse(driver.isAvailable());
        }
        verify(storage, never()).saveOrder(any());
        verifyNoInteractions(observer);
    }

    @Test
    void testSkippedBackwardAndNullStatusesUseDomainValidationWithoutMutation() {
        Order order = stored(OrderStatus.CONFIRMED, false);

        for (OrderStatus next : Arrays.asList(OrderStatus.PENDING, OrderStatus.READY,
                OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED, null)) {
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> service.updateOrderStatus(100, next));

            assertEquals(next == null ? "Order status cannot be null."
                    : "Invalid state transition from CONFIRMED to " + next, failure.getMessage());
            assertEquals(OrderStatus.CONFIRMED, order.getOrderStatus());
            assertEquals(55, order.getFinalPrice());
            assertFalse(order.isPaid());
            assertFalse(driver.isAvailable());
        }
        verify(storage, never()).saveOrder(any());
        verifyNoInteractions(observer);
    }

    @Test
    void testPaidPendingCancellationUsesDomainRejectionWithoutReleasingDriver() {
        Order order = stored(OrderStatus.PENDING, true);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> service.updateOrderStatus(100, OrderStatus.CANCELLED));

        assertEquals("Cannot cancel order: Paid orders cannot be cancelled.", failure.getMessage());
        assertEquals(OrderStatus.PENDING, order.getOrderStatus());
        assertTrue(order.isPaid());
        assertFalse(driver.isAvailable());
        verify(storage, never()).saveOrder(any());
        verifyNoInteractions(observer);
    }

    @Test
    void testSuccessfulTransitionPersistsCopyBeforeMutationAndNotifiesOnlyOnceOnRetry() {
        Order order = stored(OrderStatus.CONFIRMED, false);
        doAnswer(call -> {
            Order saved = call.getArgument(0);
            assertNotSame(order, saved);
            assertEquals(100, saved.getOrderID());
            assertEquals(OrderStatus.CONFIRMED, order.getOrderStatus());
            assertEquals(OrderStatus.PREPARING, saved.getOrderStatus());
            assertEquals(55, saved.getFinalPrice());
            assertEquals(50, saved.getTotalPrice());
            assertEquals(3, saved.getDeliveryDistance());
            assertEquals("Nablus", saved.getDeliveryAddress());
            assertEquals(CREATED, saved.getCreatedAt());
            assertSame(driver, saved.getDriver());
            verifyNoInteractions(observer);
            return null;
        }).when(storage).saveOrder(any());

        assertSame(order, service.updateOrderStatus(100, OrderStatus.PREPARING));
        assertSame(order, service.updateOrderStatus(100, OrderStatus.PREPARING));

        assertEquals(OrderStatus.PREPARING, order.getOrderStatus());
        assertEquals(CREATED, order.getCreatedAt());
        assertFalse(driver.isAvailable());
        var calls = inOrder(storage, observer);
        calls.verify(storage).saveOrder(any());
        calls.verify(observer).update(order);
        verify(storage, times(1)).saveOrder(any());
        verify(observer, times(1)).update(order);
    }

    @Test
    void testFailedPersistenceLeavesActiveStateAndDriverUnchangedWithoutNotification() {
        Order order = stored(OrderStatus.CONFIRMED, false);
        IllegalStateException failure = new IllegalStateException("Persistence unavailable");
        doThrow(failure).when(storage).saveOrder(any());

        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> service.updateOrderStatus(100, OrderStatus.PREPARING)));

        assertEquals(OrderStatus.CONFIRMED, order.getOrderStatus());
        assertFalse(order.isPaid());
        assertEquals(55, order.getFinalPrice());
        assertEquals(CREATED, order.getCreatedAt());
        assertSame(driver, order.getDriver());
        assertFalse(driver.isAvailable());
        verify(storage).saveOrder(argThat(saved -> saved != order && saved.getOrderID() == 100
                && saved.getOrderStatus() == OrderStatus.PREPARING));
        verifyNoInteractions(observer);
    }
}
