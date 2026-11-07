package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderStorage;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.example.fooddelivery.persistence.DatabaseConnection;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.example.fooddelivery.presentation.UserErrorMessages;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.example.fooddelivery.persistence.NotificationRepository;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import java.util.Arrays;

class CashPaymentEligibilityTest {
    private static final String STATUS_ERROR = "Cash payment can only be recorded while the order is out for delivery.";

    private final User customer = new User("customer", "pass", Role.Customer);
    private final Restaurant restaurant = new Restaurant(1, "Kitchen", true);
    private final Driver driver = new Driver(4, "Assigned", 2, 5);
    private final User manager = new User("manager", "pass", Role.Manger);

    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    private ManagerServices managers(OrderRepository orders, DriverRepository drivers) {
        return new ManagerServices(
                RestaurantRepository.createIsolated(),
                orders,
                drivers,
                UserRepository.createIsolated());
    }

    private Order restored(int id, OrderStatus status, boolean paid) {
        return StandardOrder.restoreFromDatabase(
                id, customer, restaurant, List.of(), 50, 3, "Nablus",
                driver, 55, paid, status);
    }

    @Test
    void everyForbiddenStatusRejectsBeforeCopyMutationSaveOrNotificationCapture() {
        OrderRepository orders = spy(OrderRepository.createIsolated());
        NotificationRepository inbox = new NotificationRepository(true);
        CustomerNotifier notifier = spy(new CustomerNotifier(inbox));
        new OrderService(orders).addObserver(notifier);

        for (OrderStatus status : OrderStatus.values()) {
            if (status == OrderStatus.OUT_FOR_DELIVERY) continue;

            for (boolean paid : new boolean[]{false, true}) {
                int id = 100 + status.ordinal() + (paid ? 1000 : 0);
                Order order = spy(restored(id, status, paid));
                orders.insertOrder(order);
                var before = inbox.findForRecipient("customer:customer");
                clearInvocations(orders, notifier, order);

                IllegalStateException failure = assertThrows(IllegalStateException.class,
                        () -> new PaymentService(orders).processCashPayment(id, 60));

                assertEquals(STATUS_ERROR, failure.getMessage());
                assertEquals(STATUS_ERROR,
                        UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE));
                assertEquals(status, order.getOrderStatus());
                assertEquals(paid, order.isPaid());
                assertEquals(55, order.getFinalPrice());
                assertEquals(50, order.getTotalPrice());
                assertSame(driver, order.getDriver());
                assertEquals(3, order.getDeliveryDistance());
                assertEquals("Nablus", order.getDeliveryAddress());

                verify(order, never()).copy();
                verify(order, never()).setPaid(anyBoolean());
                verify(order, never()).applyStateFrom(any());
                verify(orders, never()).saveOrder(any());
                verifyNoInteractions(notifier);
                assertEquals(before, inbox.findForRecipient("customer:customer"));
            }
        }
    }

    @Test
    void nullStatusRejectsBeforeAmountChecksCopyOrSave() {
        Order order = spy(new Order());
        OrderStorage storage = mock(OrderStorage.class);
        when(storage.findById(100)).thenReturn(order);

        var failure = assertThrows(IllegalStateException.class,
                () -> new PaymentService(storage).processCashPayment(100, Double.NaN));

        assertEquals(STATUS_ERROR, failure.getMessage());
        assertNull(order.getOrderStatus());
        assertFalse(order.isPaid());
        assertEquals(0, order.getFinalPrice());
        assertNull(order.getDriver());

        verify(order, never()).copy();
        verify(order, never()).setPaid(anyBoolean());
        verify(storage, never()).saveOrder(any());
    }

    @Test
    void invalidInsufficientAndNonFiniteAmountsRemainRejectedAtTheEligibleStatus() {
        for (double amount : new double[]{
                -1, 0, 54.99, Double.NaN,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            Order order = spy(restored(100, OrderStatus.OUT_FOR_DELIVERY, false));
            OrderStorage storage = mock(OrderStorage.class);
            when(storage.findById(100)).thenReturn(order);

            var failure = assertThrows(IllegalArgumentException.class,
                    () -> new PaymentService(storage).processCashPayment(100, amount));

            assertEquals("Insufficient payment amount.", failure.getMessage());
            assertFalse(order.isPaid());
            assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getOrderStatus());

            verify(order, never()).copy();
            verify(order, never()).setPaid(anyBoolean());
            verify(storage, never()).saveOrder(any());
        }
    }

    @Test
    void duplicatePaymentRemainsRejectedBeforeAmountValidationOrSaving() {
        Order order = spy(restored(100, OrderStatus.OUT_FOR_DELIVERY, true));
        OrderStorage storage = mock(OrderStorage.class);
        when(storage.findById(100)).thenReturn(order);

        var failure = assertThrows(IllegalStateException.class,
                () -> new PaymentService(storage).processCashPayment(100, Double.NaN));

        assertEquals("Order is already paid", failure.getMessage());
        assertTrue(order.isPaid());
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getOrderStatus());

        verify(order, never()).copy();
        verify(order, never()).setPaid(anyBoolean());
        verify(storage, never()).saveOrder(any());
    }

    @Test
    void persistenceFailurePreservesAllPreviousActiveState() {
        Order order = spy(restored(100, OrderStatus.OUT_FOR_DELIVERY, false));
        OrderStorage storage = mock(OrderStorage.class);
        when(storage.findById(100)).thenReturn(order);
        IllegalStateException problem = new IllegalStateException("Simulated persistence failure");

        doAnswer(call -> {
            Order attempted = call.getArgument(0);
            assertTrue(attempted.isPaid());
            assertFalse(order.isPaid());
            throw problem;
        }).when(storage).saveOrder(any());

        assertSame(problem, assertThrows(IllegalStateException.class,
                () -> new PaymentService(storage).processCashPayment(100, 55)));
        assertFalse(order.isPaid());
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getOrderStatus());
        assertEquals(55, order.getFinalPrice());
        assertEquals(50, order.getTotalPrice());
        assertSame(driver, order.getDriver());
        assertEquals(3, order.getDeliveryDistance());
        assertEquals("Nablus", order.getDeliveryAddress());
        verify(storage).saveOrder(argThat(saved ->
                saved.isPaid() && saved.getOrderStatus() == OrderStatus.OUT_FOR_DELIVERY));
        verify(order, never()).setPaid(anyBoolean());
        verify(order, never()).applyStateFrom(any());
    }

    @Test
    void managerAuthorizationStillPrecedesLookupAmountAndStatusValidation() {
        OrderRepository orders = spy(OrderRepository.createIsolated());
        ManagerServices managers = managers(orders, DriverRepository.createIsolated());
        clearInvocations(orders);

        for (User caller : Arrays.asList(
                null,
                new User("customer", "pass", Role.Customer),
                new User(" ", "pass", Role.Manger))) {
            var failure = assertThrows(SecurityException.class,
                    () -> managers.recordCashPayment(caller, 1, Double.NaN));
            assertEquals("Please sign in with a manager account.", failure.getMessage());
        }

        verifyNoInteractions(orders);
    }

    @Test
    void authorizedManagerAlsoRejectsPaymentBeforeDispatchWithoutSaving() {
        OrderRepository orders = spy(OrderRepository.createIsolated());
        var managers = managers(orders, DriverRepository.createIsolated());
        Order target = orders.findById(1);
        clearInvocations(orders);

        var failure = assertThrows(IllegalStateException.class,
                () -> managers.recordCashPayment(manager, 1, target.getFinalPrice()));

        assertEquals(STATUS_ERROR, failure.getMessage());
        assertEquals(OrderStatus.PENDING, target.getOrderStatus());
        assertFalse(target.isPaid());
        verify(orders, never()).saveOrder(any());
    }

    @Test
    void advancingToOutForDeliveryDoesNotPayAndDeliveryRequiresExplicitReceivedCashRecording() {
        OrderRepository orders = OrderRepository.createIsolated();
        DriverRepository drivers = DriverRepository.createIsolated();
        ManagerServices managers = managers(orders, drivers);
        Order target = orders.findById(1);

        managers.assignDriver(manager, 1, new NearestDriverStrategy());
        int driverId = target.getDriver().getDriverID();

        for (OrderStatus status : List.of(
                OrderStatus.CONFIRMED,
                OrderStatus.PREPARING,
                OrderStatus.READY,
                OrderStatus.OUT_FOR_DELIVERY)) {
            managers.advanceOrderStatus(manager, 1, status);
            assertEquals(status, target.getOrderStatus());
            assertFalse(target.isPaid());
            assertFalse(orders.findById(1).isPaid());
        }

        var unpaid = assertThrows(IllegalStateException.class,
                () -> managers.advanceOrderStatus(manager, 1, OrderStatus.DELIVERED));
        assertEquals("Record cash payment before marking the order as Delivered.", unpaid.getMessage());
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, target.getOrderStatus());
        assertFalse(target.isPaid());
        assertFalse(drivers.findById(driverId).isAvailable());

        assertSame(target, managers.recordCashPayment(manager, 1, target.getFinalPrice()));
        assertTrue(target.isPaid());
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, target.getOrderStatus());

        assertThrows(IllegalStateException.class,
                () -> managers.recordCashPayment(manager, 1, target.getFinalPrice()));

        assertSame(target, managers.advanceOrderStatus(manager, 1, OrderStatus.DELIVERED));
        assertTrue(target.isPaid());
        assertEquals(OrderStatus.DELIVERED, target.getOrderStatus());
        assertTrue(drivers.findById(driverId).isAvailable());
    }

    @Test
    void validCashPaymentForEveryOrderTypePersistsACopyBeforeMutatingTheActiveOrder() {
        LocalDateTime historicalTime = LocalDateTime.of(2020, 1, 1, 12, 0);
        List<Order> types = List.of(
                restored(100, OrderStatus.OUT_FOR_DELIVERY, false),
                ExpressOrder.restoreFromDatabase(
                        100, customer, restaurant, List.of(), 50, 3, "Nablus",
                        driver, 55, false, OrderStatus.OUT_FOR_DELIVERY),
                ScheduledOrder.restoreFromDatabase(
                        100, customer, restaurant, List.of(), 50, 3, "Nablus",
                        historicalTime, driver, 55, false, OrderStatus.OUT_FOR_DELIVERY));

        for (Order order : types) {
            OrderStorage storage = mock(OrderStorage.class);
            when(storage.findById(100)).thenReturn(order);

            doAnswer(call -> {
                Order saved = call.getArgument(0);
                assertFalse(order.isPaid());
                assertNotSame(order, saved);
                assertEquals(order.getClass(), saved.getClass());
                assertTrue(saved.isPaid());
                assertEquals(OrderStatus.OUT_FOR_DELIVERY, saved.getOrderStatus());
                assertEquals(55, saved.getFinalPrice());
                assertSame(driver, saved.getDriver());
                assertEquals(order.getCreatedAt(), saved.getCreatedAt());
                if (saved instanceof ScheduledOrder scheduled) {
                    assertEquals(historicalTime, scheduled.getScheduledDeliveryTime());
                }
                return null;
            }).when(storage).saveOrder(any());

            new PaymentService(storage).processCashPayment(100, 60);

            assertTrue(order.isPaid());
            assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getOrderStatus());
            assertEquals(55, order.getFinalPrice());
            verify(storage).saveOrder(any());
        }
    }
}