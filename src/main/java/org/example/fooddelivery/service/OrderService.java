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
import java.util.Objects;

public class OrderService {
    private final OrderStorage orderRepository;
    private final DriverRepository driverRepository;
    private final List<OrderObserver> observers = new ArrayList<>();
    public static final double MAX_DELIVERY_RADIUS_KM = 15.0;
    public static final double MINIMUM_ORDER_VALUE = 10.0;
    public static final double MAX_ORDER_TOTAL = 1_000_000_000.0;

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
                deliveryAddress.trim()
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
        validateOrderDetails(customer, restaurant, items, deliveryDistance, deliveryAddress);
        List<MenuItem> currentMenu = restaurant.getMenu();

        double calculatedTotal = 0.0;
        int totalQty = 0;

        for (OrderItem item : items) {
            double unitPrice = validateOrderItem(item, currentMenu);

            try {
                totalQty = Math.addExact(totalQty, item.getQuantity());
            } catch (ArithmeticException ex) {
                throw new IllegalArgumentException("Order item quantity overflow.", ex);
            }

            double lineTotal = unitPrice * item.getQuantity();
            calculatedTotal += lineTotal;
            if (!Double.isFinite(lineTotal) || !Double.isFinite(calculatedTotal) || calculatedTotal > MAX_ORDER_TOTAL) {
                throw new IllegalArgumentException("Order total numerical overflow.");
            }
        }
        if (calculatedTotal < MINIMUM_ORDER_VALUE) {
            throw new IllegalArgumentException(
                    "Order total ($" + calculatedTotal
                            + ") is below the minimum order value ($"
                            + MINIMUM_ORDER_VALUE + ")."
            );
        }

        return Math.round(calculatedTotal * 100.0) / 100.0;
    }

    private static double validateOrderItem(OrderItem item, List<MenuItem> currentMenu) {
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

        if (item.getQuantity() <= 0) {
            throw new IllegalArgumentException(
                    "Invalid quantity for item '"
                            + orderedMenuItem.getName()
                            + "'. Quantity must be greater than zero."
            );
        }

        double unitPrice = orderedMenuItem.getPrice();
        if (!Double.isFinite(unitPrice) || unitPrice <= 0 || unitPrice > MAX_ORDER_TOTAL) {
            throw new IllegalArgumentException(
                    "Invalid price for item '" + orderedMenuItem.getName() + "'."
            );
        }

        if (currentMenu == null || currentMenu.isEmpty()) {
            throw new IllegalArgumentException(
                    "Item '" + orderedMenuItem.getName() + "' is no longer on the restaurant menu."
            );
        }

        MenuItem liveItem = null;
        for (MenuItem m : currentMenu) {
            if (m != null && m.getId() == orderedMenuItem.getId()) {
                liveItem = m;
                break;
            }
        }
        if (liveItem == null) {
            throw new IllegalArgumentException(
                    "Item '" + orderedMenuItem.getName() + "' is no longer on the restaurant menu."
            );
        }
        if (!liveItem.isAvailable()) {
            throw new IllegalArgumentException(
                    "Item '" + liveItem.getName() + "' is currently unavailable."
            );
        }
        if (Double.compare(liveItem.getPrice(), unitPrice) != 0
                || !Objects.equals(liveItem.getName(), orderedMenuItem.getName())) {
            throw new IllegalArgumentException(
                    "Price discrepancy detected for item '" + liveItem.getName() + "'."
            );
        }
        return unitPrice;
    }

    private static void validateOrderDetails(User customer, Restaurant restaurant, List<OrderItem> items, double deliveryDistance, String deliveryAddress) {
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

        if (!isMeaningfulAddress(deliveryAddress)) {
            throw new IllegalArgumentException("Invalid delivery address.");
        }

        if (!Double.isFinite(deliveryDistance) || deliveryDistance <= 0 || deliveryDistance > MAX_DELIVERY_RADIUS_KM) {
            throw new IllegalArgumentException(
                    "Delivery distance is outside the serviceable zone ("
                            + MAX_DELIVERY_RADIUS_KM + " km max)."
            );
        }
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
        double recordedDistance = order.getDeliveryDistance();
        if (!Double.isFinite(distance) || distance <= 0 || distance > MAX_DELIVERY_RADIUS_KM) {
            throw new IllegalArgumentException("Invalid delivery distance.");
        }
        if (!Double.isFinite(recordedDistance) || recordedDistance <= 0 || recordedDistance > MAX_DELIVERY_RADIUS_KM) {
            throw new IllegalArgumentException("Invalid recorded order delivery distance.");
        }
        if (Math.abs(distance - recordedDistance) > 1e-6) {
            throw new IllegalArgumentException(
                    "Distance mismatch: repricing must use the order's recorded delivery distance ("
                            + recordedDistance + " km)."
            );
        }
        double finalPrice = calculateFinalPrice(order, recordedDistance, strategy);
        Order updatedCopy = order.copy();
        updatedCopy.setFinalPrice(finalPrice);
        orderRepository.saveOrder(updatedCopy);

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
                deliveryAddress.trim()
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
                deliveryAddress.trim(),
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
        if (!Double.isFinite(finalPrice) || finalPrice < 0 || finalPrice > MAX_ORDER_TOTAL) {
            throw new IllegalArgumentException("Invalid calculated final price.");
        }
        return Math.round(finalPrice * 100.0) / 100.0;
    }
    public static boolean isMeaningfulAddress(String deliveryAddress) {
        if (deliveryAddress == null) return false;
        String trimmed = deliveryAddress.trim();
        if (trimmed.length() < 3) return false;
        long letterCount = trimmed.codePoints().filter(Character::isLetter).count();
        return letterCount >= 2;
    }
}
