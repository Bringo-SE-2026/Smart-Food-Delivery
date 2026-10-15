package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;

public class DriverNotifier implements OrderObserver {
        @Override
        public void update(Order order) {
            if (order != null && order.getDriver() != null) {
                System.out.println("🚗 Driver [" + order.getDriver().getDriverName() +
                        "] notified: Order #" + order.getOrderID() +
                        " is now [" + order.getOrderStatus() + "]");
            }
        }
}
