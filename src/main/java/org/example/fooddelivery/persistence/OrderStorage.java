package org.example.fooddelivery.persistence;
import org.example.fooddelivery.domain.Order;

public interface OrderStorage {
    void saveOrder(Order order);
    Order findById(int orderID);
}
