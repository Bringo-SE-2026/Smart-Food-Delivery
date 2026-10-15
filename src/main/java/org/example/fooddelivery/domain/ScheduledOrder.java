package org.example.fooddelivery.domain;

import java.time.LocalDateTime;
import java.util.List;

public class ScheduledOrder extends Order {
    private LocalDateTime scheduledDeliveryTime;

    public ScheduledOrder() {
        super();
    }

    public ScheduledOrder(int orderID, User customer, Restaurant restaurant,List<OrderItem> orderItemList, double totalPrice, double deliveryDistance, String deliveryAddress, LocalDateTime scheduledDeliveryTime) {
        super(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress);

        if (scheduledDeliveryTime == null || !scheduledDeliveryTime.isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("Scheduled delivery time must be in the future.");
        }

        this.scheduledDeliveryTime = scheduledDeliveryTime;
    }

    public LocalDateTime getScheduledDeliveryTime() {
        return scheduledDeliveryTime;
    }

    public void setScheduledDeliveryTime(LocalDateTime scheduledDeliveryTime) {
        this.scheduledDeliveryTime = scheduledDeliveryTime;
    }
}
