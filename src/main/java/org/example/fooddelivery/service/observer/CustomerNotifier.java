package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;

public class CustomerNotifier {
    public void update(Order order) {
        System.out.println("🔔 Notification to " + order.getCustomer().getUsername() +
                ": Your order #" + order.getOrderID() +
                " status is now [" + order.getOrderStatus() + "]");
    }
}
