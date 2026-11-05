package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.example.fooddelivery.service.observer.DriverNotifier;
import org.example.fooddelivery.service.observer.RestaurantNotifier;
import org.example.fooddelivery.service.strategy.ExpressPricingStrategy;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.service.strategy.PricingStrategy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CustomerServices {
    public static final double DELIVERY_DISTANCE_KM = 3.5;
    public static final double HUB_LATITUDE = 32.2211;
    public static final double HUB_LONGITUDE = 35.2544;

    private final RestaurantRepository restaurantRepository;
    private final RestaurantService restaurants;
    private final OrderRepository orderRepository;
    private final OrderService orders;
    private final UserRepository users;

    public CustomerServices() {
        this(new RestaurantRepository(), new OrderRepository(), new UserRepository());
    }

    public CustomerServices(
            RestaurantRepository restaurants, OrderRepository orders, UserRepository users) {
        this(restaurants, orders, users, new DriverRepository());
    }

    public CustomerServices(RestaurantRepository restaurants, OrderRepository orders,
                            UserRepository users, DriverRepository drivers) {
        this.restaurantRepository = restaurants;
        this.restaurantRepository.syncFromDatabase();
        this.restaurants = new RestaurantService(restaurants);
        this.orderRepository = orders;
        this.orders = new OrderService(orders, drivers);
        this.users = users;
        this.orders.addObserver(new CustomerNotifier(orders.notifications()));
        this.orders.addObserver(new RestaurantNotifier(orders.notifications()));
        this.orders.addObserver(new DriverNotifier(orders.notifications()));
    }

    public static void requireCustomer(User user) {
        if (user == null
                || user.getRole() != Role.Customer
                || user.getUsername() == null
                || user.getUsername().isBlank())
            throw new SecurityException("Please sign in with a customer account.");
    }

    public static double calculateDeliveryDistance(User customer) {
        return calculateDeliveryDistance(customer, null, null);
    }

    public static double calculateDeliveryDistance(User customer, Restaurant restaurant) {
        return calculateDeliveryDistance(customer, restaurant, null);
    }

    public static double calculateDeliveryDistance(
            User customer, Restaurant restaurant, String overrideAddress) {
        double originLat =
                (restaurant != null && restaurant.getLatitude() != null)
                        ? restaurant.getLatitude()
                        : HUB_LATITUDE;
        double originLon =
                (restaurant != null && restaurant.getLongitude() != null)
                        ? restaurant.getLongitude()
                        : HUB_LONGITUDE;

        Double destLat = (customer != null) ? customer.getLatitude() : null;
        Double destLon = (customer != null) ? customer.getLongitude() : null;

        if (overrideAddress != null && !overrideAddress.isBlank()) {
            String trimmed = overrideAddress.trim();
            String savedAddr =
                    (customer != null && customer.getAddress() != null)
                            ? customer.getAddress().trim()
                            : "";
            if (!trimmed.equalsIgnoreCase(savedAddr)) {
                double[] resolved = resolveAddressCoordinates(trimmed);
                if (resolved == null)
                    throw new IllegalArgumentException("Choose a mapped delivery location before ordering.");
                destLat = resolved[0];
                destLon = resolved[1];
            }
        }

        if (destLat == null || destLon == null) {
            if (restaurant != null
                    && restaurant.getLatitude() != null
                    && restaurant.getLongitude() != null) {
                return computeHaversineKm(originLat, originLon, HUB_LATITUDE, HUB_LONGITUDE);
            }
            return DELIVERY_DISTANCE_KM;
        }
        return computeHaversineKm(originLat, originLon, destLat, destLon);
    }

    private static double computeHaversineKm(double lat1Deg, double lon1Deg, double lat2Deg, double lon2Deg) {
        double lat1 = Math.toRadians(lat1Deg);
        double lon1 = Math.toRadians(lon1Deg);
        double lat2 = Math.toRadians(lat2Deg);
        double lon2 = Math.toRadians(lon2Deg);
        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        double km = 6371.0 * c;

        if (km > 15.0) {
            return km;
        }

        return Math.max(0.5, ShoppingCart.roundMoney(km));
    }

    public static double[] resolveAddressCoordinates(String address) {
        if (address == null || address.isBlank()) {
            return null;
        }
        String norm = address.trim().toLowerCase(Locale.ROOT);
        if (norm.contains("rafidia") || norm.contains("رفيديا")) {
            return new double[] {32.2255, 35.2310};
        }
        if (norm.contains("makhfiya") || norm.contains("مخفية") || norm.contains("المخفية")) {
            return new double[] {32.2240, 35.2420};
        }
        if (norm.contains("askar") || norm.contains("عسكر")) {
            return new double[] {32.2190, 35.2890};
        }
        if (norm.contains("beit iba") || norm.contains("بيت ايبا") || norm.contains("بيت إيبا")) {
            return new double[] {32.2380, 35.2050};
        }
        if (norm.contains("huwara") || norm.contains("حوارة")) {
            return new double[] {32.1520, 35.2580};
        }
        if (norm.contains("anabta") || norm.contains("عنبتا")) {
            return new double[] {32.3070, 35.1180};
        }
        if (norm.contains("tulkarm") || norm.contains("طولكرم")) {
            return new double[] {32.3104, 35.0286};
        }
        if (norm.contains("jenin") || norm.contains("جنين")) {
            return new double[] {32.4607, 35.3009};
        }
        if (norm.contains("ramallah") || norm.contains("رام الله")) {
            return new double[] {31.9038, 35.2034};
        }
        if (norm.contains("qalqilya") || norm.contains("قلقيلية")) {
            return new double[] {32.1897, 34.9706};
        }
        if (norm.contains("nablus") || norm.contains("نابلس")) {
            return new double[] {32.2211, 35.2544};
        }
        return null;
    }

    public RestaurantService restaurants() {
        restaurantRepository.syncFromDatabase();
        return restaurants;
    }

    public CustomerServices customerOrders() {
        return this;
    }

    public List<Order> list(User customer) {
        requireCustomer(customer);
        orderRepository.syncFromDatabase();
        List<Order> result = new ArrayList<>();
        for (Order order : orderRepository.getAllOrders()) {
            if (order.getCustomer() != null
                    && customer.getUsername().equalsIgnoreCase(order.getCustomer().getUsername())) {
                result.add(order);
            }
        }
        if (result.isEmpty()) {
            result.addAll(orderRepository.findOrdersByCustomer(customer.getUsername()));
        }
        return result;
    }

    public Order cancel(User customer, int id) {
        synchronized (DriverRepository.class) { return cancelLocked(customer, id); }
    }

    private Order cancelLocked(User customer, int id) {
        requireCustomer(customer);
        orderRepository.syncFromDatabase();
        Order order = orderRepository.findById(id);
        if (order == null) {
            throw new IllegalArgumentException("Order with ID " + id + " not found.");
        }
        if (order.getCustomer() == null
                || !customer.getUsername().equalsIgnoreCase(order.getCustomer().getUsername())) {
            throw new SecurityException("You can only cancel your own orders.");
        }
        Order cancelled = orders.cancelOrder(id);
        return cancelled;
    }

    public UserRepository users() {
        return users;
    }

    public record Quote(double subtotal, double deliveryFee, double total) {}

    public Quote quote(ShoppingCart cart) {
        return quote(cart, null, "Standard", null);
    }

    public Quote quote(ShoppingCart cart, User customer, String orderType) {
        return quote(cart, customer, orderType, null);
    }

    public Quote quote(ShoppingCart cart, User customer, String orderType, String overrideAddress) {
        if (cart.isEmpty()) return new Quote(0, 0, 0);
        double subtotal = cart.subtotal();
        double distance = calculateDeliveryDistance(customer, cart.restaurant(), overrideAddress);
        PricingStrategy strategy = "Express".equalsIgnoreCase(orderType)
                ? new ExpressPricingStrategy()
                : new NormalPricingStrategy();
        double total = ShoppingCart.roundMoney(strategy.calculateFinalPrice(subtotal, distance));
        return new Quote(subtotal, ShoppingCart.roundMoney(total - subtotal), total);
    }

    public Order checkout(User customer, ShoppingCart.Snapshot cart, String address) {
        return checkout(customer, cart, address, "Standard", null);
    }

    public Order checkout(
            User customer,
            ShoppingCart.Snapshot cart,
            String address,
            String orderType,
            LocalDateTime scheduledTime) {
        requireCustomer(customer);
        if (cart == null || cart.restaurant() == null || cart.items().isEmpty())
            throw new IllegalArgumentException("Your cart is empty.");
        restaurantRepository.syncFromDatabase();
        Restaurant targetRestaurant = restaurantRepository.findById(cart.restaurant().getId());
        if (targetRestaurant == null || !targetRestaurant.isOpen())
            throw new IllegalArgumentException("The restaurant is no longer available.");
        List<org.example.fooddelivery.domain.OrderItem> currentItems = new ArrayList<>();
        for (org.example.fooddelivery.domain.OrderItem requested : cart.items()) {
            if (requested == null || requested.getMenuItem() == null || requested.getQuantity() <= 0)
                throw new IllegalArgumentException("Invalid cart item or quantity.");
            org.example.fooddelivery.domain.MenuItem current = targetRestaurant.getMenu().stream()
                    .filter(item -> item.getId() == requested.getMenuItem().getId())
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("An item was removed from the menu."));
            if (!current.isAvailable())
                throw new IllegalArgumentException("'" + current.getName() + "' is no longer available.");
            if (!Double.isFinite(current.getPrice()) || current.getPrice() < 0
                    || Double.compare(current.getPrice(), requested.getMenuItem().getPrice()) != 0)
                throw new IllegalArgumentException("A menu price changed. Review your cart before checkout.");
            currentItems.add(new org.example.fooddelivery.domain.OrderItem(current, requested.getQuantity()));
        }
        double distance = calculateDeliveryDistance(customer, targetRestaurant, address);
        if ("Express".equalsIgnoreCase(orderType)) {
            return orders.createExpressOrder(
                    customer, targetRestaurant, currentItems, distance, address);
        }
        if ("Scheduled".equalsIgnoreCase(orderType)) {
            return orders.createScheduledOrder(
                    customer, targetRestaurant, currentItems, distance, address, scheduledTime);
        }
        return orders.createOrder(
                customer,
                targetRestaurant,
                currentItems,
                distance,
                address,
                new NormalPricingStrategy());
    }
    public static boolean hasUsableRestaurantCoordinates(Restaurant restaurant) {
        return restaurant != null
                && restaurant.getLatitude() != null
                && restaurant.getLongitude() != null
                && Double.isFinite(restaurant.getLatitude())
                && Double.isFinite(restaurant.getLongitude())
                && restaurant.getLatitude() >= -90.0 && restaurant.getLatitude() <= 90.0
                && restaurant.getLongitude() >= -180.0 && restaurant.getLongitude() <= 180.0;
    }
}
