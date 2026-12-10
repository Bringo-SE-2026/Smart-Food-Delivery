package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.NotificationRepository;

public class RestaurantNotifier implements DurableOrderObserver {
    private final NotificationRepository notifications;

    public RestaurantNotifier() {
        this(NotificationRepository.shared());
    }

    public RestaurantNotifier(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Override
    public void update(Order order) {
        if (order == null || !(order.getRestaurant() != null)
                || order.getOrderStatus() == null) return;

        notifications.publish(
                "restaurant:" + order.getRestaurant().getId(),
                order.getOrderID(),
                NotificationMessageBuilder.buildEvent(order),
                NotificationMessageBuilder.buildMessage(order)
        );
    }
}
