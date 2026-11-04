package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderStorage;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CashPaymentEligibilityTest {
    private static final String STATUS_ERROR = "Cash payment can only be recorded while the order is out for delivery.";

    private final User customer = new User("customer", "pass", Role.Customer);
    private final Restaurant restaurant = new Restaurant(1, "Kitchen", true);
    private final Driver driver = new Driver(4, "Assigned", 2, 5);

    private Order restored(int id, OrderStatus status, boolean paid) {
        return StandardOrder.restoreFromDatabase(
                id, customer, restaurant, List.of(), 50, 3, "Nablus",
                driver, 55, paid, status);
    }

    @Test
    void everyForbiddenStatusRejectsBeforeCopyMutationOrSave() {
        for (OrderStatus status : OrderStatus.values()) {
            if (status == OrderStatus.OUT_FOR_DELIVERY) {
                continue;
            }

            for (boolean paid : new boolean[]{false, true}) {
                int id = 100 + status.ordinal() + (paid ? 1000 : 0);
                Order order = spy(restored(id, status, paid));
                OrderStorage storage = mock(OrderStorage.class);
                when(storage.findById(id)).thenReturn(order);

                IllegalStateException failure = assertThrows(IllegalStateException.class,
                        () -> new PaymentService(storage).processCashPayment(id, 60));

                assertEquals(STATUS_ERROR, failure.getMessage());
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
                verify(storage, never()).saveOrder(any());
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
}