package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;

public class CustomerNotifier implements OrderObserver {

    @Override
    public void update(Order order) {
        if (order != null && order.getCustomer() != null) {
            System.out.println("🔔 Notification to " + order.getCustomer().getUsername() +
                    ": Your order #" + order.getOrderID() +
                    " status is now [" + order.getOrderStatus() + "]");
        }
    }
}