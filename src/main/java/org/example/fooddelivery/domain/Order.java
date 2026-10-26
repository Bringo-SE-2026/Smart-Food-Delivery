package org.example.fooddelivery.domain;
import java.util.List;

/**
 * Represents a food delivery order in the BRINGO system.
 * Stores order details, including the customer, restaurant,
 * ordered items, prices, payment status, and delivery information.
 */

public class Order {
    /** The ID of the order. */
    private int orderID;
    /** The customer who placed the order. */
    private User customer;
    /** The restaurant of the order. */
    private Restaurant restaurant;
    /** The driver assigned to the order. */
    private Driver driver;
    /** The list of items in the order. */
    private List<OrderItem> orderItemList;
    /** The total price of the order. */
    private double totalPrice;
    /** The final price of the order. */
    private double finalPrice;
    /** Indicates whether the order is paid. */
    private boolean isPaid;
    /** The current status of the order. */
    private OrderStatus orderStatus;
    /** The delivery distance in kilometers. */
    private double deliveryDistance;
    /** The address where the order will be delivered. */
    private String deliveryAddress;

    /**
     * Creates an empty Order object.
     */
    public Order(){

    }

    /**
     * Creates a new order with the given information.
     * @param orderID the ID of the order
     * @param customer the customer who made the order
     * @param restaurant the restaurant of the order
     * @param orderItemList the items in the order
     * @param totalPrice the total price of the order
     * @param deliveryDistance the delivery distance in kilometers
     * @param deliveryAddress the address where the order will be delivered
     */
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

    /**
     * Returns the order ID.
     * @return the order ID
     */
    public int getOrderID() {
        return orderID;
    }

    /**
     * Returns the order customer.
     * @return the order customer
     */
    public User getCustomer() {
        return customer;
    }

    /**
     * Returns the restaurant of the order.
     * @return the restaurant
     */
    public Restaurant getRestaurant() {
        return restaurant;
    }

    /**
     * Returns the list of items in the order.
     * @return the order item list
     */
    public List<OrderItem> getOrderItemList() {
        if (orderItemList == null) return java.util.List.of();
        if (orderStatus == OrderStatus.DELIVERED || orderStatus == OrderStatus.CANCELLED)
            return java.util.Collections.unmodifiableList(orderItemList);
        return orderItemList;
    }

    /**
     * Returns the total price of the order.
     * @return the total price
     */
    public double getTotalPrice() {
        return totalPrice;
    }

    /**
     * Returns the final price of the order.
     * @return the final price
     */
    public double getFinalPrice() {
        return finalPrice;
    }

    /**
     * Checks if the order is paid.
     * @return true if the order is paid, otherwise false
     */
    public boolean isPaid() {
        return isPaid;
    }

    /**
     * Returns the current status of the order.
     * @return the order status
     */
    public OrderStatus getOrderStatus() {
        return orderStatus;
    }

    /**
     * Returns the delivery distance.
     * @return the delivery distance in kilometers
     */
    public double getDeliveryDistance() {
        return deliveryDistance;
    }

    /**
     * Returns the delivery address.
     * @return the delivery address
     */
    public String getDeliveryAddress() {
        return deliveryAddress;
    }

    /**
     * Returns the driver assigned to the order.
     * @return the driver
     */
    public Driver getDriver() {
        return driver;
    }

    /**
     * Sets the driver of the order.
     * @param driver the driver assigned to the order
     */
    public void setDriver(Driver driver) {
        if (this.orderStatus == OrderStatus.DELIVERED || this.orderStatus == OrderStatus.CANCELLED) {
            throw new IllegalStateException("Delivered or Cancelled orders cannot be modified.");
        }
        this.driver = driver;
    }

    /**
     * Updates the status of the order.
     * @param orderStatus the new order status
     */
    public void setOrderStatus(OrderStatus orderStatus) {
        if (orderStatus == null) {
            throw new IllegalArgumentException("Order status cannot be null.");
        }
        if ((this.orderStatus == OrderStatus.DELIVERED || this.orderStatus == OrderStatus.CANCELLED)
                && this.orderStatus != orderStatus) {
            throw new IllegalStateException("Delivered or Cancelled orders cannot be modified.");
        }
        this.orderStatus = orderStatus;
    }

    /**
     * Updates the final price of the order.
     * @param finalPrice the new final price
     */
    public void setFinalPrice(double finalPrice) {
        if (this.orderStatus == OrderStatus.DELIVERED || this.orderStatus == OrderStatus.CANCELLED) {
            throw new IllegalStateException("Delivered or Cancelled orders cannot be modified.");
        }
        this.finalPrice = finalPrice;
    }

    /**
     * Updates the payment status of the order.
     * @param paid true if the order is paid, otherwise false
     */
    public void setPaid(boolean paid) {
        if (this.orderStatus == OrderStatus.DELIVERED || this.orderStatus == OrderStatus.CANCELLED) {
            throw new IllegalStateException("Delivered or Cancelled orders cannot be modified.");
        }
        this.isPaid = paid;
    }

    /**
     * Returns a separate order object for changes that must be saved before publishing.
     * @return a copy with the same type, items, prices and delivery information
     */
    public Order copyForUpdate() {
        List<OrderItem> items = orderItemList == null ? java.util.List.of()
                : new java.util.ArrayList<>(orderItemList);
        Order copy;
        if (this instanceof ScheduledOrder scheduled) {
            copy = ScheduledOrder.fromStorage(orderID, customer, restaurant, items, totalPrice,
                    deliveryDistance, deliveryAddress, scheduled.getScheduledDeliveryTime());
        } else if (this instanceof ExpressOrder) {
            copy = new ExpressOrder(orderID, customer, restaurant, items, totalPrice,
                    deliveryDistance, deliveryAddress);
        } else if (this instanceof StandardOrder) {
            copy = new StandardOrder(orderID, customer, restaurant, items, totalPrice,
                    deliveryDistance, deliveryAddress);
        } else {
            copy = new Order(orderID, customer, restaurant, items, totalPrice,
                    deliveryDistance, deliveryAddress);
        }
        copy.setDriver(driver);
        copy.setFinalPrice(finalPrice);
        copy.setPaid(isPaid);
        copy.setOrderStatus(orderStatus);
        return copy;
    }

    /**
     * Calculates the total quantity of items in the order.
     * @return the total number of items
     */
    public int getTotalItemQuantity() {
        if (orderItemList == null) {
            return 0;
        }
        int totalQuantity = 0;
        for (OrderItem orderItem : orderItemList) {
            totalQuantity = Math.addExact(totalQuantity, orderItem.getQuantity());
        }
        return totalQuantity;
    }
}
