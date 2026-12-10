package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.NotificationRepository;

public class DriverNotifier implements DurableOrderObserver {
    private final NotificationRepository notifications;

    public DriverNotifier() {
        this(NotificationRepository.shared());
    }

    public DriverNotifier(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Override
    public void update(Order order) {
        if (order == null || !(order.getDriver() != null)
                || order.getOrderStatus() == null) return;

        notifications.publish(
                "driver:" + order.getDriver().getDriverID(),
                order.getOrderID(),
                NotificationMessageBuilder.buildEvent(order),
                NotificationMessageBuilder.buildMessage(order)
        );
    }
}
