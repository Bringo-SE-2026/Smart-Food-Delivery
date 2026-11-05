package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.*;
import org.example.fooddelivery.service.strategy.*;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

public final class ManagerServices {
    private final RestaurantRepository restaurantRepository;
    private final RestaurantService restaurantService;
    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final DriverRepository driverRepository;
    private final DeliveryService deliveryService;
    private final PaymentService paymentService;
    private final UserRepository userRepository;

    public ManagerServices() {
        this(
                new RestaurantRepository(),
                new OrderRepository(),
                new DriverRepository(),
                new UserRepository());
    }

    public ManagerServices(
            RestaurantRepository restaurantRepository,
            OrderRepository orderRepository,
            DriverRepository driverRepository,
            UserRepository userRepository) {
        this.restaurantRepository = Objects.requireNonNull(restaurantRepository);
        this.orderRepository = Objects.requireNonNull(orderRepository);
        this.driverRepository = Objects.requireNonNull(driverRepository);
        this.userRepository = Objects.requireNonNull(userRepository);

        this.restaurantRepository.syncFromDatabase();
        this.driverRepository.syncFromDatabase();
        this.orderRepository.syncFromDatabase();

        this.restaurantService = new RestaurantService(restaurantRepository);
        this.orderService = new OrderService(orderRepository);
        this.deliveryService = new DeliveryService(driverRepository, new NearestDriverStrategy());
        this.paymentService = new PaymentService(orderRepository);

        CustomerNotifier customerNotifier = new CustomerNotifier();
        RestaurantNotifier restaurantNotifier = new RestaurantNotifier();
        DriverNotifier driverNotifier = new DriverNotifier();

        this.orderService.addObserver(customerNotifier);
        this.orderService.addObserver(restaurantNotifier);
        this.orderService.addObserver(driverNotifier);

        this.deliveryService.addObserver(customerNotifier);
        this.deliveryService.addObserver(restaurantNotifier);
        this.deliveryService.addObserver(driverNotifier);
    }

    public static void requireManager(User user) {
        if (user == null
                || user.getRole() != Role.Manger
                || user.getUsername() == null
                || user.getUsername().isBlank()) {
            throw new SecurityException("Please sign in with a manager account.");
        }
    }

    public RestaurantRepository restaurantRepository() {
        return restaurantRepository;
    }

    public RestaurantService restaurants() {
        return restaurantService;
    }

    public OrderRepository orderRepository() {
        return orderRepository;
    }

    public OrderService orders() {
        return orderService;
    }

    public DriverRepository driverRepository() {
        return driverRepository;
    }

    public DeliveryService delivery() {
        return deliveryService;
    }

    public PaymentService payments() {
        return paymentService;
    }

    public UserRepository users() {
        return userRepository;
    }

    public List<Order> listAllOrders(User manager) {
        requireManager(manager);
        orderRepository.syncFromDatabase();
        return orderRepository.getAllOrders();
    }

    public Order advanceOrderStatus(User manager, int orderId, OrderStatus nextStatus) {
        synchronized (DriverRepository.class) { return advanceOrderStatusLocked(manager, orderId, nextStatus); }
    }

    private Order advanceOrderStatusLocked(User manager, int orderId, OrderStatus nextStatus) {
        requireManager(manager);
        orderRepository.syncFromDatabase();
        Order current = orderRepository.findById(orderId);
        if (current == null) {
            throw new NoSuchElementException("Order not found with ID: " + orderId);
        }
        if (nextStatus == OrderStatus.OUT_FOR_DELIVERY && current.getDriver() == null) {
            throw new IllegalStateException("Assign a driver before dispatching the order.");
        }
        if (nextStatus == OrderStatus.DELIVERED && !current.isPaid()) {
            throw new IllegalStateException("Record cash payment before marking the order as Delivered.");
        }
        Order updated = orderService.updateOrderStatus(orderId, nextStatus);
        if ((nextStatus == OrderStatus.DELIVERED || nextStatus == OrderStatus.CANCELLED)
                && updated.getDriver() != null) {
            updated.getDriver().setAvailable(true);
            driverRepository.saveDriver(updated.getDriver());
        }
        return updated;
    }

    public Order cancelOrder(User manager, int orderId) {
        synchronized (DriverRepository.class) { return cancelOrderLocked(manager, orderId); }
    }

    private Order cancelOrderLocked(User manager, int orderId) {
        requireManager(manager);
        orderRepository.syncFromDatabase();
        Order cancelled = orderService.cancelOrder(orderId);
        if (cancelled.getDriver() != null) {
            cancelled.getDriver().setAvailable(true);
            driverRepository.saveDriver(cancelled.getDriver());
        }
        return cancelled;
    }

    public Order applyDynamicPricing(
            User manager, int orderId, double distance, PricingStrategy strategy) {
        synchronized (DriverRepository.class) { return applyDynamicPricingLocked(manager, orderId, distance, strategy); }
    }

    private Order applyDynamicPricingLocked(
            User manager, int orderId, double distance, PricingStrategy strategy) {
        requireManager(manager);
        orderRepository.syncFromDatabase();
        orderService.calculateOrderTotal(orderId, distance, strategy);
        return orderRepository.findById(orderId);
    }

    public Order assignDriver(User manager, int orderId, DriverSelectionStrategy strategy) {
        requireManager(manager);
        synchronized (DriverRepository.class) {
            orderRepository.syncFromDatabase();
            driverRepository.syncFromDatabase();
            Order order = orderRepository.findById(orderId);
            if (order == null) {
                throw new NoSuchElementException("Order not found with ID: " + orderId);
            }
            Driver selected = deliveryService.selectEligibleDriver(order, strategy);
            Driver busyDriver = DriverRepository.copyDriver(selected);
            busyDriver.setAvailable(false);
            Order updatedCopy = order.copy();
            updatedCopy.setDriver(busyDriver);

            if (orderRepository.isTransactionalWith(driverRepository)) {
                orderRepository.assignDriverAtomically(updatedCopy, busyDriver, driverRepository);
            } else {
                driverRepository.saveDriver(busyDriver);
                try {
                    orderRepository.saveOrder(updatedCopy);
                } catch (RuntimeException ex) {
                    Driver rollbackDriver = DriverRepository.copyDriver(selected);
                    rollbackDriver.setAvailable(true);
                    try {
                        driverRepository.saveDriver(rollbackDriver);
                        selected.setAvailable(true);
                        Driver canonical = driverRepository.findById(selected.getDriverID());
                        if (canonical != null) {
                            canonical.setAvailable(true);
                        }
                    } catch (RuntimeException rollbackEx) {
                        selected.setAvailable(false);
                        Driver canonical = driverRepository.findById(selected.getDriverID());
                        if (canonical != null) {
                            canonical.setAvailable(false);
                        }
                        ex.addSuppressed(rollbackEx);
                    }
                    throw ex;
                }
            }

            selected.setAvailable(false);
            Driver canonical = driverRepository.findById(selected.getDriverID());
            if (canonical != null) {
                canonical.setAvailable(false);
            }
            if (order.getDriver() == null) order.setDriver(busyDriver);
            deliveryService.notifyDriverAssigned(order);
            return order;
        }
    }

    public Order recordCashPayment(User manager, int orderId, double amountPaid) {
        synchronized (DriverRepository.class) { return recordCashPaymentLocked(manager, orderId, amountPaid); }
    }

    private Order recordCashPaymentLocked(User manager, int orderId, double amountPaid) {
        requireManager(manager);
        orderRepository.syncFromDatabase();
        paymentService.processCashPayment(orderId, amountPaid);
        return orderRepository.findById(orderId);
    }

    public List<Restaurant> listAllRestaurants(User manager) {
        requireManager(manager);
        restaurantRepository.syncFromDatabase();
        return restaurantRepository.getAllRestaurants();
    }

    public Restaurant saveRestaurant(User manager, Restaurant restaurant) {
        requireManager(manager);
        if (restaurant != null && (restaurant.getName() == null || restaurant.getName().isBlank())) {
            throw new IllegalArgumentException("Restaurant name must not be blank.");
        }
        if (!CustomerServices.hasUsableRestaurantCoordinates(restaurant)) {
            throw new IllegalArgumentException("Select a valid restaurant location before saving.");
        }
        restaurantRepository.saveRestaurant(restaurant);
        Restaurant reloaded = restaurantRepository.findById(restaurant.getId());
        return reloaded != null ? reloaded : restaurant;
    }

    public Restaurant toggleRestaurantOpen(User manager, Restaurant current) {
        requireManager(manager);
        if (current == null) throw new IllegalArgumentException("Select a restaurant first.");
        Restaurant updated =
                new Restaurant(current.getId(), current.getName(), !current.isOpen());
        updated.setCategory(current.getCategory());
        updated.setLatitude(current.getLatitude());
        updated.setLongitude(current.getLongitude());
        for (MenuItem item : current.getMenu()) {
            updated.addMenuItem(item);
        }
        return saveRestaurant(manager, updated);
    }

    public Restaurant createMenuItem(User manager, int restaurantId, MenuItem item) {
        requireManager(manager);
        restaurantRepository.createMenuItem(restaurantId, item);
        return restaurantRepository.findById(restaurantId);
    }

    public Restaurant saveMenuItem(User manager, int restaurantId, MenuItem item) {
        requireManager(manager);
        restaurantRepository.saveMenuItem(restaurantId, item);
        return restaurantRepository.findById(restaurantId);
    }

    public List<Driver> listAllDrivers(User manager) {
        requireManager(manager);
        driverRepository.syncFromDatabase();
        return driverRepository.getAllDrivers();
    }
    public Driver createDriver(User manager, DriverDraft draft) {
        requireManager(manager);
        return driverRepository.createDriver(draft);
    }

    public Driver saveDriver(User manager, Driver driver) {
        requireManager(manager);
        driverRepository.saveDriverManually(driver, orderRepository);
        return driver;
    }
    public Restaurant createRestaurant(User manager, Restaurant restaurant) {
        requireManager(manager);
        if (restaurant != null && (restaurant.getName() == null || restaurant.getName().isBlank())) {
            throw new IllegalArgumentException("Restaurant name must not be blank.");
        }
        if (!CustomerServices.hasUsableRestaurantCoordinates(restaurant)) {
            throw new IllegalArgumentException("Select a valid restaurant location before saving.");
        }
        return restaurantRepository.createRestaurant(restaurant);
    }
}
