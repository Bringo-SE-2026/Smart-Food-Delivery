package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.OrderRepository;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.util.NoSuchElementException;

public class PaymentServiceTest {
    @Test
    void testOrderNotFound()
    {
        OrderRepository orderRepository=new OrderRepository(false);
        PaymentService paymentService=new PaymentService(orderRepository);

        assertThrows(NoSuchElementException.class,()->{paymentService.processCashPayment(2,100.0);});
    }
    @Test
    void testOrderAlreadyPaid()
    {
        OrderRepository orderRepository=new OrderRepository(false);
        Order order=orderRepository.findById(1);
        order.setPaid(true);
        PaymentService paymentService=new PaymentService(orderRepository);

        assertThrows(IllegalStateException.class,()->{paymentService.processCashPayment(1,100.0);});
    }
    @Test
    void testNegativePayment()
    {
        OrderRepository orderRepository=new OrderRepository(false);
        PaymentService paymentService=new PaymentService(orderRepository);

        assertThrows(IllegalArgumentException.class,()->{paymentService.processCashPayment(1,-100.0);});
    }
    @Test
    void testInsufficientPayment()
    {
        OrderRepository orderRepository = new OrderRepository(false);
        Order order = orderRepository.findById(1);
        order.setFinalPrice(100.0);

        PaymentService paymentService = new PaymentService(orderRepository);

        assertThrows(IllegalArgumentException.class, () -> {paymentService.processCashPayment(1, 80.0);});
    }
    @Test
    void testZeroPayment()
    {
        OrderRepository orderRepository = new OrderRepository(false);
        PaymentService paymentService = new PaymentService(orderRepository);

        assertThrows(IllegalArgumentException.class, () -> {paymentService.processCashPayment(1, 0.0);});
    }
    @Test
    void testNaNPayment()
    {
        OrderRepository orderRepository = new OrderRepository(false);
        PaymentService paymentService = new PaymentService(orderRepository);

        assertThrows(IllegalArgumentException.class, () -> {paymentService.processCashPayment(1, Double.NaN);});
    }

    @Test
    void testProcessCashPaymentWithMockitoStorage() {
        org.example.fooddelivery.persistence.OrderStorage mockStorage =
                org.mockito.Mockito.mock(org.example.fooddelivery.persistence.OrderStorage.class);
        Order order = new Order(10, null, null, java.util.Collections.emptyList(), 50.0, 3.0, "Nablus");
        order.setFinalPrice(55.0);

        org.mockito.Mockito.when(mockStorage.findById(10)).thenReturn(order);

        PaymentService paymentService = new PaymentService(mockStorage);
        paymentService.processCashPayment(10, 60.0);

        assertTrue(order.isPaid());
        org.mockito.Mockito.verify(mockStorage, org.mockito.Mockito.times(1)).saveOrder(order);
    }
    @Test
    void testSuccessfulPayment()
    {
        OrderRepository orderRepository = new OrderRepository(false);
        Order order = orderRepository.findById(1);
        order.setPaid(false);
        order.setFinalPrice(90.0);

        PaymentService paymentService = new PaymentService(orderRepository);
        paymentService.processCashPayment(1,100.0);

        assertTrue(order.isPaid());
    }
}
