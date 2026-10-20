package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderStorage;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.example.fooddelivery.service.strategy.PricingStrategy;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

public class OrderService {
    private final OrderStorage orderRepository;
    private final List<OrderObserver> observers = new ArrayList<>();

    public OrderService(OrderStorage orderRepository) {
        this.orderRepository = orderRepository;
    }

    public void addObserver(OrderObserver observer) {
        this.observers.add(observer);
    }

    private void notifyObservers(Order order) {
        for (OrderObserver observer : observers) {
            observer.update(order);
        }
    }

    public Order createOrder(User customer, Restaurant restaurant,
                             List<OrderItem> items,
                             double deliveryDistance,
                             String deliveryAddress) {

        return createOrder(
                customer,
                restaurant,
                items,
                deliveryDistance,
                deliveryAddress,
                (subtotal, distance) -> subtotal
        );
    }

    public Order createOrder(User customer, Restaurant restaurant,
                             List<OrderItem> items,
                             double deliveryDistance,
                             String deliveryAddress,
                             PricingStrategy strategy) {

        if (strategy == null) {
            throw new IllegalArgumentException("Pricing strategy cannot be null.");
        }

        if (customer == null) {
            throw new IllegalArgumentException("Customer cannot be null.");
        }

        if (restaurant == null) {
            throw new IllegalArgumentException("Restaurant cannot be null.");
        }

        if (!restaurant.isOpen()) {
            throw new IllegalArgumentException(
                    "Cannot place order: Restaurant is currently closed."
            );
        }

        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException(
                    "Order cannot be empty. Please select at least one item."
            );
        }

        if (deliveryAddress == null || deliveryAddress.trim().isEmpty()) {
            throw new IllegalArgumentException("Invalid delivery address.");
        }

        final double MAX_DELIVERY_RADIUS_KM = 15.0;

        if (deliveryDistance <= 0 || deliveryDistance > MAX_DELIVERY_RADIUS_KM) {
            throw new IllegalArgumentException(
                    "Delivery distance is outside the serviceable zone ("
                            + MAX_DELIVERY_RADIUS_KM + " km max)."
            );
        }

        double calculatedTotal = 0.0;

        for (OrderItem item : items) {

            if (item.getMenuItem() == null) {
                throw new IllegalArgumentException(
                        "Invalid menu item found in the order."
                );
            }

            if (!item.getMenuItem().isAvailable()) {
                throw new IllegalArgumentException(
                        "Item '" + item.getMenuItem().getName()
                                + "' is currently unavailable."
                );
            }

            if (item.getQuantity() <= 0) {
                throw new IllegalArgumentException(
                        "Invalid quantity for item '"
                                + item.getMenuItem().getName()
                                + "'. Quantity must be greater than zero."
                );
            }

            calculatedTotal += item.getMenuItem().getPrice()
                    * item.getQuantity();
        }

        final double MINIMUM_ORDER_VALUE = 10.0;

        if (calculatedTotal < MINIMUM_ORDER_VALUE) {
            throw new IllegalArgumentException(
                    "Order total ($" + calculatedTotal
                            + ") is below the minimum order value ($"
                            + MINIMUM_ORDER_VALUE + ")."
            );
        }

        int orderId = Math.abs(UUID.randomUUID().hashCode());

        Order newOrder = new Order(
                orderId,
                customer,
                restaurant,
                items,
                calculatedTotal,
                deliveryDistance,
                deliveryAddress
        );

        double finalPrice = strategy.calculateFinalPrice(
                calculatedTotal,
                deliveryDistance
        );

        newOrder.setFinalPrice(finalPrice);

        orderRepository.saveOrder(newOrder);
        notifyObservers(newOrder);

        return newOrder;
    }

    public Order cancelOrder(int orderId) {
        Order order = orderRepository.findById(orderId);

        if (order == null) {
            throw new IllegalArgumentException("Order with ID " + orderId + " not found.");
        }

        if (order.getOrderStatus() != OrderStatus.PENDING) {
            throw new IllegalStateException("Cannot cancel order: Order is already in '" + order.getOrderStatus() + "' state.");
        }

        order.setOrderStatus(OrderStatus.CANCELLED);
        orderRepository.saveOrder(order);

        notifyObservers(order);

        return order;
    }

    public Order updateOrderStatus(int orderId, OrderStatus newStatus) {
        Order order = orderRepository.findById(orderId);
        if (order == null) {
            throw new NoSuchElementException("Order with ID " + orderId + " not found.");
        }

        OrderStatus currentStatus = order.getOrderStatus();

        if (currentStatus == OrderStatus.DELIVERED || currentStatus == OrderStatus.CANCELLED) {
            throw new IllegalStateException("Delivered or Cancelled orders cannot be modified.");
        }

        if (!isValidTransition(currentStatus, newStatus)) {
            throw new IllegalArgumentException("Invalid state transition from " + currentStatus + " to " + newStatus);
        }

        order.setOrderStatus(newStatus);
        orderRepository.saveOrder(order);

        notifyObservers(order);

        return order;
    }

    private boolean isValidTransition(OrderStatus current, OrderStatus next) {
        if (current == null || next == null) {
            return false;
        }
        if (next == OrderStatus.CANCELLED) {
            return current == OrderStatus.PENDING;
        }

        switch (current) {
            case PENDING:
                return next == OrderStatus.CONFIRMED;
            case CONFIRMED:
                return next == OrderStatus.PREPARING;
            case PREPARING:
                return next == OrderStatus.READY;
            case READY:
                return next == OrderStatus.OUT_FOR_DELIVERY;
            case OUT_FOR_DELIVERY:
                return next == OrderStatus.DELIVERED;
            default:
                return false;
        }
    }

    public double calculateOrderTotal(int orderId, double distance, PricingStrategy strategy) {
        Order order = orderRepository.findById(orderId);
        if (order == null) {
            throw new NoSuchElementException("Order not found with ID: " + orderId);
        }

        double finalPrice = strategy.calculateFinalPrice(order.getTotalPrice(), distance);
        order.setFinalPrice(finalPrice);
        orderRepository.saveOrder(order);
        return finalPrice;
    }
}