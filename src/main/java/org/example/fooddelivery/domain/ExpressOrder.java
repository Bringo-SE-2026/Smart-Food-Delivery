package org.example.fooddelivery.domain;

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
}
