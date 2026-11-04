package org.example.fooddelivery.persistence;
import org.example.fooddelivery.domain.Order;

public interface OrderStorage {
    int allocateOrderId();
    void insertOrder(Order order);
    void saveOrder(Order order);
    Order findById(int orderID);
}
