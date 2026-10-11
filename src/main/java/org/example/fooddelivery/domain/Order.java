package org.example.fooddelivery.domain;

import java.util.List;

public class Order {
    private int orderID;
    private User customer;
    private Restaurant restaurant;
    private Driver driver;
    private List<OrderItem> orderItemList;
    private double totalPrice;
    private double finalPrice;
    private boolean isPaid;
    private OrderStatus orderStatus;
    private double deliveryDistance;
    private String deliveryAddress;

    public Order(int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
                 double totalPrice, double deliveryDistance, String deliveryAddress) {
        this.orderID = orderID;
        this.customer = customer;
        this.restaurant = restaurant;
        this.orderItemList = orderItemList;
        this.totalPrice = totalPrice;
        this.finalPrice = totalPrice;
        this.isPaid = false;
        this.orderStatus = OrderStatus.PENDING;
        this.deliveryDistance = deliveryDistance;
        this.deliveryAddress = deliveryAddress;
    }

    // Getters
    public int getOrderID() {
        return orderID;
    }

    public User getCustomer() {
        return customer;
    }

    public Restaurant getRestaurant() {
        return restaurant;
    }

    public List<OrderItem> getOrderItemList() {
        return orderItemList;
    }

    public double getTotalPrice() {
        return totalPrice;
    }

    public double getFinalPrice() {
        return finalPrice;
    }

    public boolean isPaid() {
        return isPaid;
    }

    public OrderStatus getOrderStatus() {
        return orderStatus;
    }

    public double getDeliveryDistance() {
        return deliveryDistance;
    }

    public String getDeliveryAddress() {
        return deliveryAddress;
    }

    public Driver getDriver() {
        return driver;
    }

    public void setDriver(Driver driver) {
        this.driver = driver;
    }

    public void setOrderStatus(OrderStatus orderStatus) {
        this.orderStatus = orderStatus;
    }

    public void setFinalPrice(double finalPrice) {
        this.finalPrice = finalPrice;
    }

    public void setPaid(boolean paid) {
        this.isPaid = paid;
    }

    public double getTotalAmount() {
        return this.totalPrice;
    }
}