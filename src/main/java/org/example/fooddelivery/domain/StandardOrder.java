package org.example.fooddelivery.domain;

import java.util.List;
import java.time.LocalDateTime;

public class StandardOrder extends Order{
    public StandardOrder() {
        super();
    }

    public StandardOrder(int orderID, User customer, Restaurant restaurant,List<OrderItem> orderItemList, double totalPrice, double deliveryDistance, String deliveryAddress) {
        super(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress);
    }
    private StandardOrder(int orderID, User customer, Restaurant restaurant, List<OrderItem> items,
                          double totalPrice, double distance, String address, Driver driver,
                          double finalPrice, boolean paid, OrderStatus status, LocalDateTime createdAt) {
        super(orderID, customer, restaurant, items, totalPrice, distance, address,
                driver, finalPrice, paid, status, createdAt);
    }

    public static StandardOrder restoreFromDatabase(int orderID, User customer, Restaurant restaurant,
                                                    List<OrderItem> items, double totalPrice, double distance, String address,
                                                    Driver driver, double finalPrice, boolean paid, OrderStatus status) {
        return restoreFromDatabase(orderID, customer, restaurant, items, totalPrice, distance, address,
                driver, finalPrice, paid, status, null);
    }

    public static StandardOrder restoreFromDatabase(int orderID, User customer, Restaurant restaurant,
                                                    List<OrderItem> items, double totalPrice, double distance, String address,
                                                    Driver driver, double finalPrice, boolean paid, OrderStatus status, LocalDateTime createdAt) {
        return new StandardOrder(orderID, customer, restaurant, items, totalPrice, distance, address,
                driver, finalPrice, paid, status, createdAt);
    }

    @Override
    public StandardOrder copy() {
        return restoreFromDatabase(getOrderID(), getCustomer(), getRestaurant(), getOrderItemList(),
                getTotalPrice(), getDeliveryDistance(), getDeliveryAddress(), getDriver(),
                getFinalPrice(), isPaid(), getOrderStatus(), getCreatedAt());
    }
}
