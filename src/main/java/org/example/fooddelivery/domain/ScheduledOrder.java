package org.example.fooddelivery.domain;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.time.Instant;
import java.util.Objects;

public class ScheduledOrder extends Order {
    private LocalDateTime scheduledDeliveryTime;
    private transient Clock validationClock = Clock.systemDefaultZone();

    public ScheduledOrder() {
        super();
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
        Clock effectiveInitClock = (clock != null) ? clock : Clock.systemDefaultZone();
        LocalDateTime currentTime = LocalDateTime.now(effectiveInitClock);
        if (scheduledDeliveryTime == null || !scheduledDeliveryTime.isAfter(currentTime)) {
            throw new IllegalArgumentException("Scheduled delivery time must be in the future.");
        }

        this.scheduledDeliveryTime = scheduledDeliveryTime;
        this.validationClock = (clock != null && !Instant.EPOCH.equals(clock.instant()))
                ? clock
                : Clock.systemDefaultZone();
    }

    private ScheduledOrder(int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
                           double totalPrice, double deliveryDistance, String deliveryAddress,
                           LocalDateTime restoredDeliveryTime, Driver driver, double finalPrice,
                           boolean paid, OrderStatus status, LocalDateTime createdAt) {
        super(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress,
                driver, finalPrice, paid, status, createdAt);
        if (restoredDeliveryTime == null) {
            throw new IllegalArgumentException("Scheduled delivery time cannot be null.");
        }
        this.scheduledDeliveryTime = restoredDeliveryTime;
        this.validationClock = Clock.systemDefaultZone();
    }

    public static ScheduledOrder restoreFromDatabase(
            int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
            double totalPrice, double deliveryDistance, String deliveryAddress,
            LocalDateTime historicalScheduledTime) {
        return new ScheduledOrder(orderID, customer, restaurant, orderItemList,
                totalPrice, deliveryDistance, deliveryAddress, historicalScheduledTime,
                null, totalPrice, false, OrderStatus.PENDING, null);
    }

    public static ScheduledOrder restoreFromDatabase(
            int orderID, User customer, Restaurant restaurant, List<OrderItem> items,
            double totalPrice, double distance, String address, LocalDateTime historicalScheduledTime,
            Driver driver, double finalPrice, boolean paid, OrderStatus status) {
        return restoreFromDatabase(orderID, customer, restaurant, items, totalPrice, distance,
                address, historicalScheduledTime, driver, finalPrice, paid, status, null);
    }

    public static ScheduledOrder restoreFromDatabase(
            int orderID, User customer, Restaurant restaurant, List<OrderItem> items,
            double totalPrice, double distance, String address, LocalDateTime historicalScheduledTime,
            Driver driver, double finalPrice, boolean paid, OrderStatus status, LocalDateTime createdAt) {
        return new ScheduledOrder(orderID, customer, restaurant, items, totalPrice, distance,
                address, historicalScheduledTime, driver, finalPrice, paid, status, createdAt);
    }

    public LocalDateTime getScheduledDeliveryTime() {
        return scheduledDeliveryTime;
    }

    public void setScheduledDeliveryTime(LocalDateTime scheduledDeliveryTime) {
        ensureMutable();
        validateNewScheduledTime(scheduledDeliveryTime);
        this.scheduledDeliveryTime = scheduledDeliveryTime;
    }

    private void validateNewScheduledTime(LocalDateTime time) {
        Clock activeClock = (validationClock != null) ? validationClock : Clock.systemDefaultZone();
        if (time == null || !time.isAfter(LocalDateTime.now(activeClock))) {
            throw new IllegalArgumentException("Scheduled delivery time must be in the future.");
        }
    }

    @Override
    public ScheduledOrder copy() {
        ScheduledOrder copy = restoreFromDatabase(getOrderID(), getCustomer(), getRestaurant(), getOrderItemList(),
                getTotalPrice(), getDeliveryDistance(), getDeliveryAddress(), scheduledDeliveryTime,
                getDriver(), getFinalPrice(), isPaid(), getOrderStatus(), getCreatedAt());
        copy.validationClock = validationClock;
        return copy;
    }

    @Override
    protected final void validateAdditionalStateFrom(Order source) {
        LocalDateTime proposed = ((ScheduledOrder) source).scheduledDeliveryTime;
        if (proposed == null) throw new IllegalArgumentException("Scheduled delivery time cannot be null.");
        if (!Objects.equals(scheduledDeliveryTime, proposed)) validateNewScheduledTime(proposed);
    }

    @Override
    protected final void applyAdditionalStateFrom(Order source) {
        ensureMutable();
        validateAdditionalStateFrom(source);
        scheduledDeliveryTime = ((ScheduledOrder) source).scheduledDeliveryTime;
    }

    @Override
    public boolean equals(Object o) {
        if (!super.equals(o)) return false;
        ScheduledOrder that = (ScheduledOrder) o;
        return Objects.equals(scheduledDeliveryTime, that.scheduledDeliveryTime);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), scheduledDeliveryTime);
    }
}
