package org.example.fooddelivery.domain;
import java.util.List;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Objects;

/**
 * Represents a food delivery order in the BRINGO system.
 * Stores order details, including the customer, restaurant,
 * ordered items, prices, payment status, and delivery information.
 */

public class Order {
    /** The ID of the order. */
    private int orderID;
    /** Original creation time; null means unknown legacy creation time. */
    private final LocalDateTime createdAt;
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
        createdAt = null;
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
        this(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress,
                LocalDateTime.now().truncatedTo(ChronoUnit.MICROS));
    }
    /**
     * Creates an unpaid Pending order using an explicit creation time.
     * @param orderID the order ID
     * @param customer the customer
     * @param restaurant the restaurant
     * @param orderItemList the items to shallow-copy
     * @param totalPrice the finite, non-negative subtotal
     * @param deliveryDistance the delivery distance
     * @param deliveryAddress the delivery address
     * @param createdAt the original creation time, or null if unknown
     * @throws IllegalArgumentException if the subtotal is invalid
     */
    protected Order(int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
                    double totalPrice, double deliveryDistance, String deliveryAddress,
                    LocalDateTime createdAt) {
        if (!Double.isFinite(totalPrice) || totalPrice < 0) {
            throw new IllegalArgumentException("Invalid order total price.");
        }
        this.orderID = orderID;
        this.createdAt = createdAt;
        this.customer = customer;
        this.restaurant = restaurant;
        this.orderItemList = orderItemList == null ? null : new ArrayList<>(orderItemList);
        this.totalPrice = totalPrice;
        this.finalPrice = totalPrice;
        this.isPaid = false;
        this.orderStatus = OrderStatus.PENDING;
        this.deliveryDistance = deliveryDistance;
        this.deliveryAddress = deliveryAddress;
    }

    /**
     * Restores stored order state with an unknown creation time.
     * @param orderID the order ID
     * @param customer the customer
     * @param restaurant the restaurant
     * @param orderItemList the stored items
     * @param totalPrice the subtotal
     * @param deliveryDistance the delivery distance
     * @param deliveryAddress the delivery address
     * @param driver the assigned driver, or null
     * @param finalPrice the final price
     * @param paid the stored payment flag
     * @param status the stored status
     * @throws IllegalArgumentException if stored prices, status or driver data are invalid
     */
    protected Order(int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
                    double totalPrice, double deliveryDistance, String deliveryAddress,
                    Driver driver, double finalPrice, boolean paid, OrderStatus status) {
        this(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance, deliveryAddress,
                driver, finalPrice, paid, status, null);
    }

    /**
     * Restores stored order state without replaying runtime transitions.
     * @param orderID the order ID
     * @param customer the customer
     * @param restaurant the restaurant
     * @param orderItemList the stored items
     * @param totalPrice the subtotal
     * @param deliveryDistance the delivery distance
     * @param deliveryAddress the delivery address
     * @param driver the assigned driver, or null
     * @param finalPrice the final price
     * @param paid the stored payment flag
     * @param status the stored status
     * @param createdAt the original creation time, or null if unknown
     * @throws IllegalArgumentException if stored prices, status or driver data are invalid
     */
    protected Order(int orderID, User customer, Restaurant restaurant, List<OrderItem> orderItemList,
                    double totalPrice, double deliveryDistance, String deliveryAddress,
                    Driver driver, double finalPrice, boolean paid, OrderStatus status,
                    LocalDateTime createdAt) {
        this(orderID, customer, restaurant, orderItemList, totalPrice, deliveryDistance,
                deliveryAddress, createdAt);
        validateStoredState(driver, finalPrice, status);
        this.driver = driver;
        this.finalPrice = finalPrice;
        this.isPaid = paid;
        this.orderStatus = status;
    }

    /**
     * Creates an order from stored fields with an unknown creation time.
     * @param orderID the order ID
     * @param customer the customer
     * @param restaurant the restaurant
     * @param items the stored items
     * @param totalPrice the subtotal
     * @param deliveryDistance the delivery distance
     * @param deliveryAddress the delivery address
     * @param driver the assigned driver, or null
     * @param finalPrice the final price
     * @param paid the stored payment flag
     * @param status the stored status
     * @return a restored order
     * @throws IllegalArgumentException if stored prices, status or driver data are invalid
     */
    public static Order restoreFromDatabase(int orderID, User customer, Restaurant restaurant,
                                            List<OrderItem> items, double totalPrice, double deliveryDistance, String deliveryAddress,
                                            Driver driver, double finalPrice, boolean paid, OrderStatus status) {
        return restoreFromDatabase(orderID, customer, restaurant, items, totalPrice, deliveryDistance,
                deliveryAddress, driver, finalPrice, paid, status, null);
    }

    /**
     * Creates an order from stored fields while preserving its creation time.
     * @param orderID the order ID
     * @param customer the customer
     * @param restaurant the restaurant
     * @param items the stored items
     * @param totalPrice the subtotal
     * @param deliveryDistance the delivery distance
     * @param deliveryAddress the delivery address
     * @param driver the assigned driver, or null
     * @param finalPrice the final price
     * @param paid the stored payment flag
     * @param status the stored status
     * @param createdAt the original creation time, or null if unknown
     * @return a restored order
     * @throws IllegalArgumentException if stored prices, status or driver data are invalid
     */
    public static Order restoreFromDatabase(int orderID, User customer, Restaurant restaurant,
                                            List<OrderItem> items, double totalPrice, double deliveryDistance, String deliveryAddress,
                                            Driver driver, double finalPrice, boolean paid, OrderStatus status, LocalDateTime createdAt) {
        return new Order(orderID, customer, restaurant, items, totalPrice, deliveryDistance,
                deliveryAddress, driver, finalPrice, paid, status, createdAt);
    }

    /**
     * Validates stored mutable state.
     * @param driver the assigned driver, or null
     * @param finalPrice the final price
     * @param status the stored status
     * @throws IllegalArgumentException if the supplied state is invalid
     */
    private static void validateStoredState(Driver driver, double finalPrice, OrderStatus status) {
        if (status == null) throw new IllegalArgumentException("Order status cannot be null.");
        if (!Double.isFinite(finalPrice) || finalPrice < 0) {
            throw new IllegalArgumentException("Invalid final price.");
        }
        if (driver != null) {
            Driver.validateData(driver.getDriverID(), driver.getDriverName(),
                    driver.getDistance(), driver.getEtaMinutes());
        }
    }

    /**
     * Checks whether the order can still be modified.
     * @throws IllegalStateException if the order is delivered or cancelled
     */
    protected final void ensureMutable() {
        if (this.orderStatus == OrderStatus.DELIVERED || this.orderStatus == OrderStatus.CANCELLED) {
            throw new IllegalStateException("Delivered or Cancelled orders cannot be modified.");
        }
    }

    /**
     * Returns the original creation time.
     * @return the creation time, or null if unknown
     */
    public final LocalDateTime getCreatedAt() {
        return createdAt;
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
        if (orderItemList == null) {
            return null;
        }
        return java.util.Collections.unmodifiableList(orderItemList);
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
        ensureMutable();
        this.driver = driver;
    }
    /**
     * Validates a runtime status transition without changing the order.
     * Allows sequential progress and cancellation of unpaid Pending orders.
     * Terminal orders reject all transitions, including the same status.
     *
     * @param next the requested status
     * @throws IllegalArgumentException if the status is null or the transition is invalid
     * @throws IllegalStateException if the order is terminal or cancellation is forbidden
     */
    public final void validateStatusTransition(OrderStatus next) {
        if (next == null) throw new IllegalArgumentException("Order status cannot be null.");
        ensureMutable();

        if (next == OrderStatus.CANCELLED) {
            if (isPaid) {
                throw new IllegalStateException("Cannot cancel order: Paid orders cannot be cancelled.");
            }
            if (orderStatus != OrderStatus.PENDING) {
                throw new IllegalStateException(
                        "Cannot cancel order: Order is already in '" + orderStatus + "' state.");
            }
            return;
        }

        if (orderStatus != null && next == orderStatus) return;

        boolean valid = orderStatus != null && switch (orderStatus) {
            case PENDING -> next == OrderStatus.CONFIRMED;
            case CONFIRMED -> next == OrderStatus.PREPARING;
            case PREPARING -> next == OrderStatus.READY;
            case READY -> next == OrderStatus.OUT_FOR_DELIVERY;
            case OUT_FOR_DELIVERY -> next == OrderStatus.DELIVERED;
            default -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid state transition from " + orderStatus + " to " + next);
        }
    }

    /**
     * Updates the status of the order.
     * @param orderStatus the new order status
     */
    public final void setOrderStatus(OrderStatus orderStatus) {
        validateStatusTransition(orderStatus);
        this.orderStatus = orderStatus;
    }

    /**
     * Updates the final price of the order.
     * @param finalPrice the new final price
     */
    public void setFinalPrice(double finalPrice) {
        ensureMutable();
        if (!Double.isFinite(finalPrice) || finalPrice < 0) {
            throw new IllegalArgumentException("Invalid final price.");
        }
        this.finalPrice = finalPrice;
    }

    /**
     * Updates the payment status of the order.
     * @param paid true if the order is paid, otherwise false
     */
    public void setPaid(boolean paid) {
        ensureMutable();
        this.isPaid = paid;
    }

    /**
     * Returns a separate order object for changes that must be saved before publishing.
     * @return a copy with the same type, items, prices and delivery information
     */
    public Order copy() {
        return restoreFromDatabase(orderID, customer, restaurant, orderItemList,
                totalPrice, deliveryDistance, deliveryAddress, driver,
                finalPrice, isPaid, orderStatus, createdAt);
    }
    /**
     * Applies validated mutable state from an order with the same ID and concrete type.
     * Retains the target's identity, creation time, items and delivery details.
     * Does not persist changes or send notifications.
     *
     * @param source the proposed order state
     * @throws IllegalArgumentException if the source or its state is invalid
     * @throws IllegalStateException if the target is terminal or cancellation is forbidden
     */
    public final void applyStateFrom(Order source) {
        if (source == null) throw new IllegalArgumentException("Source order cannot be null.");
        ensureMutable();

        if (orderID != source.orderID || getClass() != source.getClass()) {
            throw new IllegalArgumentException("Order state must have the same ID and concrete type.");
        }

        validateStoredState(source.driver, source.finalPrice, source.orderStatus);
        validateStatusTransition(source.orderStatus);

        if (source.orderStatus == OrderStatus.CANCELLED && source.isPaid) {
            throw new IllegalStateException("Cannot cancel order: Paid orders cannot be cancelled.");
        }

        validateAdditionalStateFrom(source);
        applyAdditionalStateFrom(source);

        this.driver = source.driver;
        this.finalPrice = source.finalPrice;
        this.isPaid = source.isPaid;
        this.orderStatus = source.orderStatus;
    }

    /**
     * Validates subtype-specific state before any changes are applied.
     * The base implementation performs no additional validation.
     *
     * @param source the proposed state with matching ID and concrete type
     */
    protected void validateAdditionalStateFrom(Order source) { }

    /**
     * Applies subtype-specific state after validation.
     * The base implementation performs no additional changes.
     *
     * @param source the validated state with matching ID and concrete type
     */
    protected void applyAdditionalStateFrom(Order source) { }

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
            if (orderItem != null) {
                totalQuantity = Math.addExact(totalQuantity, orderItem.getQuantity());
            }
        }
        return totalQuantity;
    }
    /**
     * Calculates the base delivery fee using 1.50 per kilometre.
     *
     * @return the fee rounded to two decimal places, or zero for an invalid distance
     */
    public double getBaseDeliveryFee() {
        if (!Double.isFinite(deliveryDistance) || deliveryDistance <= 0) {
            return 0.0;
        }
        return Math.round(deliveryDistance * 1.5 * 100.0) / 100.0;
    }

    /**
     * Calculates the base delivery fee plus the Express fee when applicable.
     *
     * @return the delivery charge rounded to two decimal places
     */
    public double getDeliveryCharge() {
        double base = getBaseDeliveryFee();
        if (this instanceof ExpressOrder express) {
            base += express.getExpressFee();
        }
        return Math.round(base * 100.0) / 100.0;
    }

    /**
     * Calculates the adjustment beyond the subtotal and delivery charge.
     *
     * @return a negative discount or positive surcharge, rounded to two decimal places
     */
    public double getPriceAdjustment() {
        return Math.round((finalPrice - (totalPrice + getDeliveryCharge())) * 100.0) / 100.0;
    }

    /**
     * Compares concrete type, ID, prices, payment, status, distance and address.
     * Creation time, customer, restaurant, driver and items are not compared.
     *
     * @param o the object to compare
     * @return true if the compared fields and concrete types match
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Order order = (Order) o;
        return orderID == order.orderID
                && Double.compare(order.totalPrice, totalPrice) == 0
                && Double.compare(order.finalPrice, finalPrice) == 0
                && isPaid == order.isPaid
                && Double.compare(order.deliveryDistance, deliveryDistance) == 0
                && orderStatus == order.orderStatus
                && Objects.equals(deliveryAddress, order.deliveryAddress);
    }

    /**
     * Calculates a hash using the fields compared by equals.
     * Participating fields should not change while the order is used as a hash key.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(orderID, totalPrice, finalPrice, isPaid,
                orderStatus, deliveryDistance, deliveryAddress);
    }
}
