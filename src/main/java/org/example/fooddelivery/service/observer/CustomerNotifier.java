package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.NotificationRepository;

public class CustomerNotifier implements DurableOrderObserver {
    private final NotificationRepository notifications;

    public CustomerNotifier() {
        this(NotificationRepository.shared());
    }

    public CustomerNotifier(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    @Override
    public void update(Order order) {
        if (order == null || !(order.getCustomer() != null) || order.getOrderStatus() == null) return;
        if (order.getCustomer().getUsername() == null || order.getCustomer().getUsername().isBlank()) return;
        String driver = order.getDriver() == null ? "" : " Driver: " + order.getDriver().getDriverName() + ".";
        String event = order.getOrderStatus().name() + "/"
                + (order.getDriver() == null ? "none" : order.getDriver().getDriverID());
        notifications.publish(NotificationRepository.customerRecipient(order.getCustomer().getUsername()), order.getOrderID(), event,
                "Order #" + order.getOrderID() + " is now "
                        + order.getOrderStatus().name().replace('_', ' ') + "." + driver);
    }
}
