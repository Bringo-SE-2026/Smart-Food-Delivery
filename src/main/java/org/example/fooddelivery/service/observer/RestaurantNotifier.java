package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;

    public class RestaurantNotifier implements OrderObserver {
        @Override
        public void update(Order order) {
            if (order != null && order.getRestaurant() != null) {
                System.out.println("🏪 Restaurant [" + order.getRestaurant().getName() +
                        "] notified: Order #" + order.getOrderID() +
                        " is now [" + order.getOrderStatus() + "]");
            }
        }
}
