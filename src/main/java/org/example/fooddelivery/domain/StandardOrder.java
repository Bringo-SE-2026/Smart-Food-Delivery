package org.example.fooddelivery.domain;

import java.util.List;

public class StandardOrder extends Order{
    public StandardOrder() {
        super();
    }

    public StandardOrder(int orderID, User customer, Restaurant restaurant,List<OrderItem> orderItemList, double totalPrice, double deliveryDistance, String deliveryAddress) {
        super(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress);
    }
}
