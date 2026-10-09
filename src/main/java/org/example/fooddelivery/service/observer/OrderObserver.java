package org.example.fooddelivery.service.observer;

import org.example.fooddelivery.domain.Order;

public interface OrderObserver {
    void update(Order order);
}
