package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.OrderStorage;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.service.observer.DurableOrderObserver;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.example.fooddelivery.service.strategy.ExpressPricingStrategy;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.service.strategy.PricingStrategy;

import java.time.LocalDateTime;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;

public class OrderService {
    private final OrderStorage orderRepository;
    private final DriverRepository driverRepository;
    private final List<OrderObserver> observers = new ArrayList<>();
    public static final double MAX_DELIVERY_RADIUS_KM = 15.0;
    public static final double MINIMUM_ORDER_VALUE = 10.0;

    public OrderService(OrderStorage orderRepository) {
        this(orderRepository, null);
    }

    public OrderService(OrderStorage orderRepository, DriverRepository driverRepository) {
        this.orderRepository = orderRepository;
        this.driverRepository = driverRepository;
    }

    public void addObserver(OrderObserver observer) {
        if (observer == null) return;
        this.observers.add(observer);
        if (observer instanceof DurableOrderObserver durable && orderRepository instanceof OrderRepository repository)
            repository.addNotificationObserver(durable);
    }

    private void notifyObservers(Order order) {
        for (OrderObserver observer : observers) {
            if (observer instanceof DurableOrderObserver && orderRepository instanceof OrderRepository) continue;
            try {
                observer.update(order);
            } catch (RuntimeException exception) {
                java.util.logging.Logger.getLogger(OrderService.class.getName())
                        .log(java.util.logging.Level.WARNING, "Order notification failed", exception);
            }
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
                new NormalPricingStrategy()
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

        double subtotal = validateAndCalculateSubtotal(
                customer, restaurant, items, deliveryDistance, deliveryAddress);
        Order newOrder = new StandardOrder(
                orderRepository.allocateOrderId(),
                customer,
                restaurant,
                items,
                subtotal,
                deliveryDistance,
                deliveryAddress
        );
        newOrder.setFinalPrice(calculateFinalPrice(newOrder, deliveryDistance, strategy));
        orderRepository.insertOrder(newOrder);
        notifyObservers(newOrder);
        return newOrder;
    }

    public static boolean isValidDeliveryAddress(String deliveryAddress) {
        if (deliveryAddress == null) {
            return false;
        }
        String trimmed = deliveryAddress.trim();
        if (trimmed.length() < 2) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isLetterOrDigit(trimmed.codePointAt(i))) {
                return true;
            }
        }
        return false;
    }

    private double validateAndCalculateSubtotal(User customer, Restaurant restaurant,
                                                List<OrderItem> items,
                                                double deliveryDistance,
                                                String deliveryAddress) {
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

        if (!isValidDeliveryAddress(deliveryAddress)) {
            throw new IllegalArgumentException("Invalid delivery address.");
        }


        if (!Double.isFinite(deliveryDistance) || deliveryDistance <= 0 || deliveryDistance > MAX_DELIVERY_RADIUS_KM) {
            throw new IllegalArgumentException(
                    "Delivery distance is outside the serviceable zone ("
                            + MAX_DELIVERY_RADIUS_KM + " km max)."
            );
        }

        List<MenuItem> restaurantMenu = restaurant.getMenu();
        boolean checkMenuOwnership = restaurantMenu != null && !restaurantMenu.isEmpty();

        double calculatedTotal = 0.0;

        for (OrderItem item : items) {

            if (item == null || item.getMenuItem() == null) {
                throw new IllegalArgumentException(
                        "Invalid menu item found in the order."
                );
            }

            MenuItem orderedMenuItem = item.getMenuItem();

            if (!orderedMenuItem.isAvailable()) {
                throw new IllegalArgumentException(
                        "Item '" + orderedMenuItem.getName()
                                + "' is currently unavailable."
                );
            }

            if (checkMenuOwnership) {
                MenuItem matchingInMenu = null;
                for (MenuItem menuEntry : restaurantMenu) {
                    if (menuEntry != null && menuEntry.getId() == orderedMenuItem.getId()) {
                        matchingInMenu = menuEntry;
                        break;
                    }
                }
                if (matchingInMenu == null) {
                    throw new IllegalArgumentException(
                            "Item '" + orderedMenuItem.getName()
                                    + "' does not belong to restaurant '" + restaurant.getName() + "'."
                    );
                }
                if (!matchingInMenu.isAvailable()) {
                    throw new IllegalArgumentException(
                            "Item '" + matchingInMenu.getName()
                                    + "' is currently unavailable."
                    );
                }
            }

            if (item.getQuantity() <= 0) {
                throw new IllegalArgumentException(
                        "Invalid quantity for item '"
                                + orderedMenuItem.getName()
                                + "'. Quantity must be greater than zero."
                );
            }

            if (!Double.isFinite(orderedMenuItem.getPrice()) || orderedMenuItem.getPrice() < 0)
                throw new IllegalArgumentException("Invalid menu price.");
            calculatedTotal += orderedMenuItem.getPrice() * item.getQuantity();
            if (!Double.isFinite(calculatedTotal))
                throw new IllegalArgumentException("Order amount is too large.");
        }

        if (calculatedTotal < MINIMUM_ORDER_VALUE) {
            throw new IllegalArgumentException(
                    "Order total ($" + calculatedTotal
                            + ") is below the minimum order value ($"
                            + MINIMUM_ORDER_VALUE + ")."
            );
        }

        return calculatedTotal;
    }

    public Order cancelOrder(int orderId) {
        synchronized (DriverRepository.class) { return cancelOrderLocked(orderId); }
    }

    private Order cancelOrderLocked(int orderId) {
        Order order = orderRepository.findById(orderId);

        if (order == null) {
            throw new IllegalArgumentException("Order with ID " + orderId + " not found.");
        }

        if (order.isPaid()) throw new IllegalStateException("Paid orders cannot be cancelled.");
        if (order.getOrderStatus() != OrderStatus.PENDING) {
            throw new IllegalStateException("Cannot cancel order: Order is already in '" + order.getOrderStatus() + "' state.");
        }

        return transitionOrderWithDriverRelease(order, OrderStatus.CANCELLED);
    }

    public Order updateOrderStatus(int orderId, OrderStatus newStatus) {
        synchronized (DriverRepository.class) { return updateOrderStatusLocked(orderId, newStatus); }
    }

    private Order updateOrderStatusLocked(int orderId, OrderStatus newStatus) {
        Order order = orderRepository.findById(orderId);
        if (order == null) {
            throw new NoSuchElementException("Order with ID " + orderId + " not found.");
        }

        OrderStatus currentStatus = order.getOrderStatus();

        order.validateStatusTransition(newStatus);
        if (currentStatus == newStatus) return order;
        if (newStatus == OrderStatus.CANCELLED || newStatus == OrderStatus.DELIVERED)
            return transitionOrderWithDriverRelease(order, newStatus);

        Order updated =order.copy();
        updated.setOrderStatus(newStatus);
        orderRepository.saveOrder(updated);
        if (order.getOrderStatus() != newStatus) order.applyStateFrom(updated);

        notifyObservers(order);

        return order;
    }

    private Order transitionOrderWithDriverRelease(Order order, OrderStatus targetStatus) {
        Order updatedCopy = order.copy();

        Driver assignedDriver = order.getDriver();
        Driver canonicalDriver = (assignedDriver != null && driverRepository != null)
                ? driverRepository.findById(assignedDriver.getDriverID())
                : null;
        boolean prevAssignedAvailable = assignedDriver != null && assignedDriver.isAvailable();
        boolean prevCanonicalAvailable = canonicalDriver != null && canonicalDriver.isAvailable();

        if (assignedDriver != null) {
            Driver releasedDriver = DriverRepository.copyDriver(assignedDriver);
            releasedDriver.setAvailable(true);
            updatedCopy.setDriver(releasedDriver);
            updatedCopy.setOrderStatus(targetStatus);

            if (orderRepository instanceof OrderRepository orderRepo
                    && orderRepo.isTransactionalWith(driverRepository)) {
                orderRepo.releaseDriverAtomically(updatedCopy, releasedDriver, driverRepository);
            } else {
                if (driverRepository != null) {
                    driverRepository.saveDriver(releasedDriver);
                }
                try {
                    orderRepository.saveOrder(updatedCopy);
                } catch (RuntimeException ex) {
                    if (driverRepository != null) {
                        Driver restoreDriver = DriverRepository.copyDriver(assignedDriver);
                        restoreDriver.setAvailable(prevAssignedAvailable);
                        try {
                            driverRepository.saveDriver(restoreDriver);
                            assignedDriver.setAvailable(prevAssignedAvailable);
                            if (canonicalDriver != null) {
                                canonicalDriver.setAvailable(prevCanonicalAvailable);
                            }
                        } catch (RuntimeException rollbackEx) {
                            assignedDriver.setAvailable(true);
                            if (canonicalDriver != null) {
                                canonicalDriver.setAvailable(true);
                            }
                            ex.addSuppressed(rollbackEx);
                        }
                    } else {
                        assignedDriver.setAvailable(prevAssignedAvailable);
                    }
                    throw ex;
                }
            }

            assignedDriver.setAvailable(true);
            if (canonicalDriver != null) {
                canonicalDriver.setAvailable(true);
            }
            if (order.getOrderStatus() != targetStatus) {
                order.applyStateFrom(updatedCopy);
            }
        } else {
            updatedCopy.setOrderStatus(targetStatus);
            orderRepository.saveOrder(updatedCopy);
            if (order.getOrderStatus() != targetStatus) {
                order.applyStateFrom(updatedCopy);
            }
        }

        notifyObservers(order);
        return order;
    }

    public double calculateOrderTotal(int orderId, double distance, PricingStrategy strategy) {
        synchronized (DriverRepository.class) { return calculateOrderTotalLocked(orderId, distance, strategy); }
    }

    private double calculateOrderTotalLocked(int orderId, double distance, PricingStrategy strategy) {
        Order order = orderRepository.findById(orderId);
        if (order == null) {
            throw new NoSuchElementException("Order not found with ID: " + orderId);
        }

        if (order.getOrderStatus() == OrderStatus.DELIVERED || order.getOrderStatus() == OrderStatus.CANCELLED || order.isPaid()) {
            throw new IllegalStateException("Delivered, cancelled, or paid orders cannot be modified.");
        }
        if (!Double.isFinite(distance) || distance <= 0 || distance > 15.0
                || Math.abs(distance - order.getDeliveryDistance()) > 0.001)
            throw new IllegalArgumentException("Repricing must use the recorded delivery distance.");
        double finalPrice = calculateFinalPrice(order, distance, strategy);
        Order updated =order.copy();
        updated.setFinalPrice(finalPrice);
        orderRepository.saveOrder(updated);
        order.setFinalPrice(finalPrice);
        return finalPrice;
    }

    public ExpressOrder createExpressOrder(User customer, Restaurant restaurant,
                                           List<OrderItem> items,
                                           double deliveryDistance,
                                           String deliveryAddress) {
        return createExpressOrder(customer, restaurant, items, deliveryDistance, deliveryAddress, new ExpressPricingStrategy());
    }

    public ExpressOrder createExpressOrder(User customer, Restaurant restaurant,
                                           List<OrderItem> items,
                                           double deliveryDistance,
                                           String deliveryAddress,
                                           PricingStrategy strategy) {
        PricingStrategy effectiveStrategy = strategy != null ? strategy : new ExpressPricingStrategy();
        double subtotal = validateAndCalculateSubtotal(
                customer, restaurant, items, deliveryDistance, deliveryAddress);
        ExpressOrder express = new ExpressOrder(
                orderRepository.allocateOrderId(),
                customer,
                restaurant,
                items,
                subtotal,
                deliveryDistance,
                deliveryAddress
        );
        express.setFinalPrice(calculateFinalPrice(express, deliveryDistance, effectiveStrategy));
        orderRepository.insertOrder(express);
        notifyObservers(express);
        return express;
    }

    public ScheduledOrder createScheduledOrder(User customer, Restaurant restaurant,
                                               List<OrderItem> items,
                                               double deliveryDistance,
                                               String deliveryAddress,
                                               LocalDateTime scheduledDeliveryTime) {
        return createScheduledOrder(customer, restaurant, items, deliveryDistance, deliveryAddress,
                scheduledDeliveryTime, new NormalPricingStrategy());
    }

    public ScheduledOrder createScheduledOrder(User customer, Restaurant restaurant,
                                               List<OrderItem> items,
                                               double deliveryDistance,
                                               String deliveryAddress,
                                               LocalDateTime scheduledDeliveryTime,
                                               PricingStrategy strategy) {
        if (scheduledDeliveryTime == null || !scheduledDeliveryTime.isAfter(LocalDateTime.now())) {
            throw new IllegalArgumentException("Scheduled delivery time must be in the future.");
        }
        PricingStrategy effectiveStrategy = strategy != null ? strategy : new NormalPricingStrategy();
        double subtotal = validateAndCalculateSubtotal(
                customer, restaurant, items, deliveryDistance, deliveryAddress);
        ScheduledOrder scheduled = new ScheduledOrder(
                orderRepository.allocateOrderId(),
                customer,
                restaurant,
                items,
                subtotal,
                deliveryDistance,
                deliveryAddress,
                scheduledDeliveryTime
        );
        scheduled.setFinalPrice(calculateFinalPrice(scheduled, deliveryDistance, effectiveStrategy));
        orderRepository.insertOrder(scheduled);
        notifyObservers(scheduled);
        return scheduled;
    }

    private double calculateFinalPrice(Order order, double distance, PricingStrategy strategy) {
        if (strategy == null) {
            throw new IllegalArgumentException("Pricing strategy cannot be null.");
        }
        double finalPrice = strategy.calculateFinalPrice(order.getTotalPrice(), distance);
        if (order instanceof ExpressOrder express && !(strategy instanceof ExpressPricingStrategy)) {
            finalPrice += express.getExpressFee();
        }
        return finalPrice;
    }
    public static boolean isMeaningfulAddress(String deliveryAddress) {
        if (deliveryAddress == null) return false;
        String trimmed = deliveryAddress.trim();
        if (trimmed.length() < 3) return false;
        long letterCount = trimmed.codePoints().filter(Character::isLetter).count();
        return letterCount >= 2;
    }
}
