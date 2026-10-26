package org.example.fooddelivery.domain;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

public class ScheduledOrder extends Order {
    private LocalDateTime scheduledDeliveryTime;
    private final Clock clock;

    public ScheduledOrder() {
        super();
        this.clock = Clock.systemDefaultZone();
    }

    public ScheduledOrder(int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
                          double totalPrice, double deliveryDistance, String deliveryAddress,
                          LocalDateTime scheduledDeliveryTime) {
        this(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance,
                deliveryAddress, scheduledDeliveryTime, Clock.systemDefaultZone());
    }

    public ScheduledOrder(int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
                          double totalPrice, double deliveryDistance, String deliveryAddress,
                          LocalDateTime scheduledDeliveryTime, Clock clock) {
        super(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress);
        this.clock = (clock != null) ? clock : Clock.systemDefaultZone();
        validateAndSetScheduledTime(scheduledDeliveryTime);
    }

    public static ScheduledOrder fromStorage(int orderID, User customer, Restaurant restaurant,
                                             List<OrderItem> items, double total, double distance, String address, LocalDateTime date) {
        if (date == null) throw new IllegalArgumentException("Saved schedule cannot be null.");
        // Historical delivery times are valid when reading existing orders.
        return new ScheduledOrder(orderID, customer, restaurant, items, total, distance,
                address, date, Clock.systemDefaultZone(), true);
    }

    private ScheduledOrder(int orderID, User customer, Restaurant restaurant, List<OrderItem> items,
                           double total, double distance, String address, LocalDateTime date, Clock clock, boolean stored) {
        super(orderID, customer, restaurant, items, total, distance, address);
        this.clock = clock;
        this.scheduledDeliveryTime = java.util.Objects.requireNonNull(date);
    }

    public LocalDateTime getScheduledDeliveryTime() {
        return scheduledDeliveryTime;
    }

    public void setScheduledDeliveryTime(LocalDateTime scheduledDeliveryTime) {
        if (getOrderStatus() == OrderStatus.DELIVERED || getOrderStatus() == OrderStatus.CANCELLED) {
            throw new IllegalStateException("Delivered or Cancelled orders cannot be modified.");
        }
        validateAndSetScheduledTime(scheduledDeliveryTime);
    }

    private void validateAndSetScheduledTime(LocalDateTime scheduledDeliveryTime) {
        LocalDateTime currentTime = LocalDateTime.now(this.clock);
        if (scheduledDeliveryTime == null || !scheduledDeliveryTime.isAfter(currentTime)) {
            throw new IllegalArgumentException("Scheduled delivery time must be in the future.");
        }
        this.scheduledDeliveryTime = scheduledDeliveryTime;
    }
}
