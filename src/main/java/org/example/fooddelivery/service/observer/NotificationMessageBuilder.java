package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;

final class NotificationMessageBuilder {

    private NotificationMessageBuilder() {
    }

    static String buildEvent(Order order) {
        return order.getOrderStatus().name() + "/"
                + (order.getDriver() == null
                ? "none" : order.getDriver().getDriverID());
    }

    static String buildMessage(Order order) {
        String driver = order.getDriver() == null
                ? ""
                : " Driver: " + order.getDriver().getDriverName() + ".";

        return "Order #" + order.getOrderID() + " is now "
                + order.getOrderStatus().name().replace('_', ' ')
                + "." + driver;
    }
}