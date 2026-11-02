package org.example.fooddelivery.domain;

import java.time.LocalDateTime;
import java.util.List;

public class ExpressOrder extends Order {
    public static final double EXPRESS_FEE = 5.0;

    public ExpressOrder() {
        super();
    }

    public ExpressOrder(int orderID, User customer, Restaurant restaurant,List<OrderItem> orderItemList, double totalPrice,double deliveryDistance, String deliveryAddress) {
        super(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress);
        setFinalPrice(totalPrice + EXPRESS_FEE);
    }

    public double getExpressFee() {
        return EXPRESS_FEE;
    }
    private ExpressOrder(int orderID, User customer, Restaurant restaurant, List<OrderItem> items,
                         double totalPrice, double distance, String address, Driver driver,
                         double finalPrice, boolean paid, OrderStatus status, LocalDateTime createdAt) {
        super(orderID, customer, restaurant, items, totalPrice, distance, address,
                driver, finalPrice, paid, status, createdAt);
    }

    public static ExpressOrder restoreFromDatabase(int orderID, User customer, Restaurant restaurant,
                                                   List<OrderItem> items, double totalPrice, double distance, String address,
                                                   Driver driver, double finalPrice, boolean paid, OrderStatus status) {
        return restoreFromDatabase(orderID, customer, restaurant, items, totalPrice, distance, address,
                driver, finalPrice, paid, status, null);
    }

    public static ExpressOrder restoreFromDatabase(int orderID, User customer, Restaurant restaurant,
                                                   List<OrderItem> items, double totalPrice, double distance, String address,
                                                   Driver driver, double finalPrice, boolean paid, OrderStatus status, LocalDateTime createdAt) {
        return new ExpressOrder(orderID, customer, restaurant, items, totalPrice, distance, address,
                driver, finalPrice, paid, status, createdAt);
    }

    @Override
    public ExpressOrder copy() {
        return restoreFromDatabase(getOrderID(), getCustomer(), getRestaurant(), getOrderItemList(),
                getTotalPrice(), getDeliveryDistance(), getDeliveryAddress(), getDriver(),
                getFinalPrice(), isPaid(), getOrderStatus(), getCreatedAt());
    }
}
