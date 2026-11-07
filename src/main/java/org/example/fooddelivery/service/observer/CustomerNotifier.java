package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.persistence.NotificationOutbox;
import org.example.fooddelivery.persistence.NotificationRepository;

import java.util.regex.Pattern;

public class CustomerNotifier implements DurableOrderObserver {
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9_+%-]+(?:\\.[A-Za-z0-9_+%-]+)*@(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,63}");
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
        String recipient = order.getCustomer().getUsername().trim();
        if (order.getOrderStatus() == OrderStatus.DELIVERED && order.getRestaurant() != null
                && recipient.length() <= 254 && recipient.indexOf('@') <= 64
                && EMAIL.matcher(recipient).matches()) {
            String name = order.getCustomer().getFullName();
            if (name == null || name.isBlank()) name = "there";
            String restaurant = order.getRestaurant().getName();
            NotificationOutbox.captureDeliveryEmail(order.getOrderID(), recipient,
                    "Your BRINGO order #" + order.getOrderID() + " has been delivered",
                    "Hi " + name + ", your order #" + order.getOrderID() + " from " + restaurant
                            + " has been delivered. Thank you for ordering with BRINGO!");
        }
    }
}
