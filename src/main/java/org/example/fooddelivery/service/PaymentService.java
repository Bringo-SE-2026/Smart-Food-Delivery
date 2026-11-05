package org.example.fooddelivery.service;
import java.util.NoSuchElementException;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.OrderStorage;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.domain.OrderStatus;

public class PaymentService {
    private final OrderStorage orderStorage;
    public PaymentService(OrderStorage orderStorage)
    {
        this.orderStorage = orderStorage;
    }
    public void processCashPayment(int orderId, double amountPaid)
    {
        synchronized (DriverRepository.class) { processCashPaymentLocked(orderId, amountPaid); }
    }

    private void processCashPaymentLocked(int orderId, double amountPaid)
    {
        Order order= orderStorage.findById(orderId);
        if(order ==null)
        {
            throw new NoSuchElementException("Order not found");
        }
        if (order.getOrderStatus() != OrderStatus.OUT_FOR_DELIVERY) {
            throw new IllegalStateException(
                    "Cash payment can only be recorded while the order is out for delivery.");
        }
        if(order.isPaid())
        {
            throw new IllegalStateException("Order is already paid");
        }
        if(!Double.isFinite(amountPaid)||amountPaid<=0|| amountPaid < order.getFinalPrice())
        {
            throw new IllegalArgumentException("Insufficient payment amount.");
        }
        Order updatedCopy = order.copy();
        updatedCopy.setPaid(true);
        orderStorage.saveOrder(updatedCopy);

        order.setPaid(true);
    }
}
