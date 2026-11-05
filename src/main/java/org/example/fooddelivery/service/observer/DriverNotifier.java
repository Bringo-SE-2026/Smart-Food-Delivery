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
        if (order == null || !(order.getDriver() != null) || order.getOrderStatus() == null) return;
        String driver = order.getDriver() == null ? "" : " Driver: " + order.getDriver().getDriverName() + ".";
        String event = order.getOrderStatus().name() + "/"
                + (order.getDriver() == null ? "none" : order.getDriver().getDriverID());
        notifications.publish("driver:" + order.getDriver().getDriverID(), order.getOrderID(), event,
                "Order #" + order.getOrderID() + " is now "
                        + order.getOrderStatus().name().replace('_', ' ') + "." + driver);
    }
}
