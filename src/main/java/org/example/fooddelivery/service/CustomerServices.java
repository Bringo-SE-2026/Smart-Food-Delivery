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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.OrderItem;
import org.example.fooddelivery.domain.OrderStatus;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.example.fooddelivery.domain.Notification;
import org.example.fooddelivery.persistence.NotificationRepository;
import java.util.Collection;

public final class CustomerServices {
    public static final double DELIVERY_DISTANCE_KM = 3.5;
    public static final double HUB_LATITUDE = 32.2211;
    public static final double HUB_LONGITUDE = 35.2544;

    private final RestaurantRepository restaurantRepository;
    private final RestaurantService restaurants;
    private final OrderRepository orderRepository;
    private final OrderService orders;
    private final UserRepository users;
    private final DriverRepository drivers;
    private static final Pattern COORD_PATTERN =
            Pattern.compile(
                    "(?<![\\d-])(-?\\d{1,3}\\.\\d{1,16})\\s{0,20},\\s{0,20}(-?\\d{1,3}\\.\\d{1,16})(?!\\d)");

    private static final Map<String, double[]> RECOGNIZED_ADDRESS_COORDS = new LinkedHashMap<>();
    private static final Logger LOGGER = Logger.getLogger(CustomerServices.class.getName());

    static {
        RECOGNIZED_ADDRESS_COORDS.put("rafidia", new double[]{32.2265, 35.2320});
        RECOGNIZED_ADDRESS_COORDS.put("رفيديا", new double[]{32.2265, 35.2320});
        RECOGNIZED_ADDRESS_COORDS.put("beit wazan", new double[]{32.2315, 35.2110});
        RECOGNIZED_ADDRESS_COORDS.put("بيت وزن", new double[]{32.2315, 35.2110});
        RECOGNIZED_ADDRESS_COORDS.put("old city", new double[]{32.2185, 35.2615});
        RECOGNIZED_ADDRESS_COORDS.put("البلدة القديمة", new double[]{32.2185, 35.2615});
        RECOGNIZED_ADDRESS_COORDS.put("balata", new double[]{32.2080, 35.2860});
        RECOGNIZED_ADDRESS_COORDS.put("بلاطة", new double[]{32.2080, 35.2860});
        RECOGNIZED_ADDRESS_COORDS.put("askar", new double[]{32.2210, 35.2930});
        RECOGNIZED_ADDRESS_COORDS.put("عسكر", new double[]{32.2210, 35.2930});
        RECOGNIZED_ADDRESS_COORDS.put("huwara", new double[]{32.1520, 35.2580});
        RECOGNIZED_ADDRESS_COORDS.put("حوارة", new double[]{32.1520, 35.2580});
        RECOGNIZED_ADDRESS_COORDS.put("anabta", new double[]{32.3070, 35.1190});
        RECOGNIZED_ADDRESS_COORDS.put("عنبتا", new double[]{32.3070, 35.1190});
        RECOGNIZED_ADDRESS_COORDS.put("tulkarm", new double[]{32.3104, 35.0286});
        RECOGNIZED_ADDRESS_COORDS.put("طولكرم", new double[]{32.3104, 35.0286});
        RECOGNIZED_ADDRESS_COORDS.put("jenin", new double[]{32.4607, 35.3009});
        RECOGNIZED_ADDRESS_COORDS.put("جنين", new double[]{32.4607, 35.3009});
        RECOGNIZED_ADDRESS_COORDS.put("qalqilya", new double[]{32.1897, 34.9706});
        RECOGNIZED_ADDRESS_COORDS.put("قلقيلية", new double[]{32.1897, 34.9706});
        RECOGNIZED_ADDRESS_COORDS.put("ramallah", new double[]{31.9038, 35.2034});
        RECOGNIZED_ADDRESS_COORDS.put("رام الله", new double[]{31.9038, 35.2034});
        RECOGNIZED_ADDRESS_COORDS.put("hebron", new double[]{31.5326, 35.0998});
        RECOGNIZED_ADDRESS_COORDS.put("الخليل", new double[]{31.5326, 35.0998});
        RECOGNIZED_ADDRESS_COORDS.put("bethlehem", new double[]{31.7054, 35.2024});
        RECOGNIZED_ADDRESS_COORDS.put("بيت لحم", new double[]{31.7054, 35.2024});
        RECOGNIZED_ADDRESS_COORDS.put("jericho", new double[]{31.8611, 35.4618});
        RECOGNIZED_ADDRESS_COORDS.put("أريحا", new double[]{31.8611, 35.4618});
        RECOGNIZED_ADDRESS_COORDS.put("jerusalem", new double[]{31.7683, 35.2137});
        RECOGNIZED_ADDRESS_COORDS.put("القدس", new double[]{31.7683, 35.2137});
        RECOGNIZED_ADDRESS_COORDS.put("nablus", new double[]{32.2250, 35.2600});
        RECOGNIZED_ADDRESS_COORDS.put("نابلس", new double[]{32.2250, 35.2600});
        RECOGNIZED_ADDRESS_COORDS.put("maadi", new double[]{29.9602, 31.2569});
        RECOGNIZED_ADDRESS_COORDS.put("zamalek", new double[]{30.0609, 31.2197});
        RECOGNIZED_ADDRESS_COORDS.put("dokki", new double[]{30.0385, 31.2122});
        RECOGNIZED_ADDRESS_COORDS.put("giza", new double[]{30.0131, 31.2089});
        RECOGNIZED_ADDRESS_COORDS.put("nasr city", new double[]{30.0561, 31.3301});
        RECOGNIZED_ADDRESS_COORDS.put("heliopolis", new double[]{30.0866, 31.3220});
        RECOGNIZED_ADDRESS_COORDS.put("cairo", new double[]{30.0444, 31.2357});
    }
    private record ItemFingerprint(int itemId, int quantity) {}

    private record RequestFingerprint(
            int restaurantId,
            List<ItemFingerprint> items,
            String cleanAddress,
            String effectiveOrderType,
            LocalDateTime scheduledTime) {
        private RequestFingerprint {
            items = List.copyOf(items);
        }
    }

    private record SubmissionRecord(
            String submissionId,
            String normalizedUsername,
            RequestFingerprint request,
            Order savedOrder,
            double[] destCoords,
            boolean profileSyncPending) {
        @Override
        public boolean equals(Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof SubmissionRecord other)) return false;

            return profileSyncPending == other.profileSyncPending
                    && Objects.equals(submissionId, other.submissionId)
                    && Objects.equals(normalizedUsername, other.normalizedUsername)
                    && Objects.equals(request, other.request)
                    && Objects.equals(savedOrder, other.savedOrder)
                    && Arrays.equals(destCoords, other.destCoords);
        }

        @Override
        public int hashCode() {
            int result = Objects.hash(
                    submissionId, normalizedUsername, request, savedOrder, profileSyncPending);
            return 31 * result + Arrays.hashCode(destCoords);
        }

        @Override
        public String toString() {
            return "SubmissionRecord[submissionId=" + submissionId
                    + ", normalizedUsername=" + normalizedUsername
                    + ", request=" + request
                    + ", savedOrder=" + savedOrder
                    + ", destCoords=" + Arrays.toString(destCoords)
                    + ", profileSyncPending=" + profileSyncPending + "]";
        }
        SubmissionRecord withProfileSyncPending(boolean pending) {
            return new SubmissionRecord(
                    submissionId,
                    normalizedUsername,
                    request,
                    savedOrder,
                    destCoords,
                    pending);
        }
    }

    private final ConcurrentHashMap<String, SubmissionRecord> completedSubmissions =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> submissionLocks =
            new ConcurrentHashMap<>();
    private volatile String lastCheckoutWarning;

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
        if (!"JavaFX Application Thread".equals(Thread.currentThread().getName())) {
            this.restaurantRepository.syncFromDatabase();
        }
        this.restaurants = new RestaurantService(restaurants);
        this.orderRepository = orders;
        this.orders = new OrderService(orders, drivers);
        this.users = users;
        this.drivers = drivers;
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
        double[] destCoords = resolveDestinationCoordinates(customer, customer != null ? customer.getAddress() : null);
        if (destCoords == null) {
            throw new IllegalArgumentException("Could not resolve delivery location coordinates.");
        }
        return Math.max(0.5, haversineKm(HUB_LATITUDE, HUB_LONGITUDE, destCoords[0], destCoords[1]));
    }

    public static double calculateDeliveryDistance(User customer, Restaurant restaurant) {
        return calculateDeliveryDistance(customer, restaurant, customer != null ? customer.getAddress() : null);
    }

    public static boolean hasUsableRestaurantCoordinates(Restaurant restaurant) {
        return restaurant != null && restaurant.hasUsableCoordinates();
    }


    public static double calculateDeliveryDistance(User customer, Restaurant restaurant, String deliveryAddress) {
        if (!hasUsableRestaurantCoordinates(restaurant)) {
            throw new IllegalArgumentException(
                    "Restaurant coordinates are missing or invalid; cannot validate delivery distance.");
        }

        double[] destCoords = resolveDestinationCoordinates(customer, deliveryAddress);
        if (destCoords == null) {
            throw new IllegalArgumentException(
                    "Could not resolve delivery location coordinates for the specified address.");
        }

        double km = haversineKm(restaurant.getLatitude(), restaurant.getLongitude(), destCoords[0], destCoords[1]);
        return Math.max(0.5, km);
    }

    public static double[] resolveDestinationCoordinates(User customer, String deliveryAddress) {
        String trimmedDelivery = (deliveryAddress != null && !deliveryAddress.isBlank())
                ? deliveryAddress.trim()
                : null;
        String customerAddress = (customer != null && customer.getAddress() != null && !customer.getAddress().isBlank())
                ? customer.getAddress().trim()
                : null;
        String effectiveAddress = trimmedDelivery != null ? trimmedDelivery : customerAddress;

        double[] explicitCoords = parseExplicitCoordinates(effectiveAddress);
        if (explicitCoords != null) {
            return explicitCoords;
        }

        boolean hasCustomerCoords = customer != null
                && customer.getLatitude() != null
                && customer.getLongitude() != null
                && Double.isFinite(customer.getLatitude())
                && Double.isFinite(customer.getLongitude())
                && customer.getLatitude() >= -90.0 && customer.getLatitude() <= 90.0
                && customer.getLongitude() >= -180.0 && customer.getLongitude() <= 180.0;

        boolean addressUnchanged = trimmedDelivery == null
                || (customerAddress != null && trimmedDelivery.equalsIgnoreCase(customerAddress));

        if (addressUnchanged && hasCustomerCoords) {
            return new double[]{customer.getLatitude(), customer.getLongitude()};
        }

        return parseRecognizedAddress(effectiveAddress);
    }

    private static double[] parseExplicitCoordinates(String deliveryAddress) {
        if (deliveryAddress == null || deliveryAddress.isBlank()) {
            return null;
        }
        Matcher m = COORD_PATTERN.matcher(deliveryAddress);
        if (m.find()) {
            try {
                double lat = Double.parseDouble(m.group(1));
                double lon = Double.parseDouble(m.group(2));
                if (Double.isFinite(lat) && Double.isFinite(lon)
                        && lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0) {
                    return new double[]{lat, lon};
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    public static double[] parseRecognizedAddress(String deliveryAddress) {
        if (deliveryAddress == null || deliveryAddress.isBlank()) {
            return null;
        }
        double[] explicit = parseExplicitCoordinates(deliveryAddress);
        if (explicit != null) {
            return explicit;
        }
        String normalized = deliveryAddress.trim().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, double[]> entry : RECOGNIZED_ADDRESS_COORDS.entrySet()) {
            if (normalized.contains(entry.getKey())) {
                return new double[]{entry.getValue()[0], entry.getValue()[1]};
            }
        }
        return null;
    }

    private static double haversineKm(double lat1Deg, double lon1Deg, double lat2Deg, double lon2Deg) {
        double lat1 = Math.toRadians(lat1Deg);
        double lon1 = Math.toRadians(lon1Deg);
        double lat2 = Math.toRadians(lat2Deg);
        double lon2 = Math.toRadians(lon2Deg);
        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return 6371.0 * c;
    }

    public RestaurantService restaurants() {
        if (!"JavaFX Application Thread".equals(Thread.currentThread().getName())) {
            restaurantRepository.syncFromDatabase();
        }
        return restaurants;
    }
    public CustomerServices customerOrders() {
        return this;
    }
    public OrderService orders() {
        return orders;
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
        requireCustomer(customer);
        synchronized (DriverRepository.class) {
            orderRepository.syncFromDatabase();
            if (drivers != null) {
                drivers.syncFromDatabase();
            }
            Order order = orderRepository.findById(id);
            if (order == null) {
                throw new IllegalArgumentException("Order with ID " + id + " not found.");
            }
            if (order.getCustomer() == null
                    || !customer.getUsername().equalsIgnoreCase(order.getCustomer().getUsername())) {
                throw new SecurityException("You can only cancel your own orders.");
            }
            Order cancelled = orders.cancelOrder(id);
            for (Map.Entry<String, SubmissionRecord> entry : completedSubmissions.entrySet()) {
                SubmissionRecord rec = entry.getValue();
                if (rec != null && rec.savedOrder() != null && rec.savedOrder().getOrderID() == id) {
                    completedSubmissions.put(entry.getKey(), rec.withProfileSyncPending(false));
                }
            }
            return cancelled;
        }
    }

    public UserRepository users() {
        return users;
    }

    public record Quote(double subtotal, double deliveryFee, double total) {}

    public Quote quote(ShoppingCart cart) {
        return quote(cart, null, "Standard");
    }

    public Quote quote(ShoppingCart cart, User customer, String orderType) {
        return quote(cart, customer, orderType, customer != null ? customer.getAddress() : null);
    }
    public static final class QuoteUnavailableException extends IllegalArgumentException {
        public QuoteUnavailableException(String message) { super(message); }
    }

    public Quote quote(ShoppingCart cart, User customer, String orderType, String deliveryAddress) {
        if (cart == null || cart.isEmpty()) return new Quote(0, 0, 0);
        return quote(cart.restaurant(), cart.subtotal(), customer, orderType, deliveryAddress);
    }
    public Quote quote(Restaurant restaurant, double subtotal, User customer, String orderType, String deliveryAddress) {
        if (!OrderService.isMeaningfulAddress(deliveryAddress)) {
            throw new QuoteUnavailableException(
                    "Enter a valid delivery address or choose your delivery location on Home.");
        }
        if (!hasUsableRestaurantCoordinates(restaurant)) {
            throw new QuoteUnavailableException(
                    "This restaurant's location is missing or invalid. Delivery cannot be quoted.");
        }
        final double distance;
        try {
            distance = calculateDeliveryDistance(customer, restaurant, deliveryAddress);
        } catch (IllegalArgumentException ex) {
            throw new QuoteUnavailableException(
                    "Could not resolve this delivery location. Enter a recognized address or choose your location on Home.");
        }
        if (!Double.isFinite(distance) || distance <= 0 || distance > OrderService.MAX_DELIVERY_RADIUS_KM) {
            throw new QuoteUnavailableException("This location is outside the 15 km delivery zone. Choose a closer delivery location.");
        }
        PricingStrategy strategy = "Express".equalsIgnoreCase(orderType)
                ? new ExpressPricingStrategy()
                : new NormalPricingStrategy();
        double total = ShoppingCart.roundMoney(strategy.calculateFinalPrice(subtotal, distance));
        return new Quote(subtotal, ShoppingCart.roundMoney(total - subtotal), total);
    }
    public String getLastCheckoutWarning() {
        return lastCheckoutWarning;
    }

    public String consumeLastCheckoutWarning() {
        String warning = lastCheckoutWarning;
        lastCheckoutWarning = null;
        return warning;
    }

    public String consumeLastAddressUpdateWarning() {
        return consumeLastCheckoutWarning();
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
        return checkout(
                customer,
                cart,
                address,
                orderType,
                scheduledTime,
                cart != null ? cart.submissionId() : null);
    }

    public Order checkout(
            User customer,
            ShoppingCart.Snapshot cart,
            String address,
            String orderType,
            LocalDateTime scheduledTime,
            String submissionId) {
        requireCustomer(customer);
        if (cart == null || cart.restaurant() == null || cart.items() == null || cart.items().isEmpty()) {
            throw new IllegalArgumentException("Order cannot be empty. Please select at least one item.");
        }
        if (!OrderService.isMeaningfulAddress(address)) {
            throw new IllegalArgumentException("Invalid delivery address.");
        }

        List<ItemFingerprint> itemFingerprints = new ArrayList<>(cart.items().size());
        for (OrderItem cartItem : cart.items()) {
            if (cartItem == null || cartItem.getMenuItem() == null) {
                throw new IllegalArgumentException("Invalid menu item found in the order.");
            }
            if (cartItem.getQuantity() <= 0) {
                throw new IllegalArgumentException("Quantity must be greater than zero.");
            }
            MenuItem snapshotItem = cartItem.getMenuItem();
            if (!Double.isFinite(snapshotItem.getPrice()) || snapshotItem.getPrice() <= 0) {
                throw new IllegalArgumentException("Invalid item price.");
            }
            itemFingerprints.add(new ItemFingerprint(snapshotItem.getId(), cartItem.getQuantity()));
        }

        String cleanAddress = address.trim();
        String effectiveType = (orderType == null || orderType.isBlank())
                ? "STANDARD"
                : orderType.trim().toUpperCase(Locale.ROOT);
        LocalDateTime effectiveScheduledTime =
                "SCHEDULED".equals(effectiveType) ? scheduledTime : null;
        String normalizedUser = customer.getUsername().trim().toLowerCase(Locale.ROOT);
        String rawSubmissionId = (submissionId != null && !submissionId.isBlank())
                ? submissionId.trim()
                : cart.submissionId();
        String effectiveSubmissionId = (rawSubmissionId != null && !rawSubmissionId.isBlank())
                ? rawSubmissionId.trim()
                : UUID.randomUUID().toString();

        RequestFingerprint currentFingerprint = new RequestFingerprint(
                cart.restaurant().getId(),
                itemFingerprints,
                cleanAddress,
                effectiveType,
                effectiveScheduledTime);

        Object lock = submissionLocks.computeIfAbsent(effectiveSubmissionId, k -> new Object());
        synchronized (lock) {
            SubmissionRecord existing = completedSubmissions.get(effectiveSubmissionId);
            if (existing != null) {
                if (!existing.normalizedUsername().equals(normalizedUser)) {
                    throw new SecurityException("Submission ID belongs to another customer.");
                }
                if (!existing.request().equals(currentFingerprint)) {
                    throw new IllegalArgumentException(
                            "Submission ID '" + effectiveSubmissionId
                                    + "' cannot be reused with conflicting checkout details.");
                }
                lastCheckoutWarning = null;
                Order persisted = orderRepository.findById(existing.savedOrder().getOrderID());
                Order resultOrder = persisted != null ? persisted : existing.savedOrder();
                if (existing.profileSyncPending()
                        && resultOrder.getOrderStatus() != OrderStatus.CANCELLED
                        && resultOrder.getOrderStatus() != OrderStatus.DELIVERED) {
                    boolean synced = tryUpdateCustomerProfileAfterCheckout(
                            customer, cleanAddress, existing.destCoords(), resultOrder);
                    if (synced) {
                        completedSubmissions.put(
                                effectiveSubmissionId,
                                existing.withProfileSyncPending(false));
                    }
                }
                return resultOrder;
            }

            restaurantRepository.syncFromDatabase();
            Restaurant currentRestaurant = restaurantRepository.findById(cart.restaurant().getId());
            if (currentRestaurant == null) {
                throw new IllegalArgumentException("Selected restaurant is no longer available.");
            }
            if (!currentRestaurant.isOpen()) {
                throw new IllegalArgumentException("Cannot place order: Restaurant is currently closed.");
            }

            List<MenuItem> liveMenu = currentRestaurant.getMenu();
            if (liveMenu == null || liveMenu.isEmpty()) {
                throw new IllegalArgumentException("Restaurant menu is currently unavailable.");
            }

            List<OrderItem> validatedItems = new ArrayList<>();
            for (OrderItem cartItem : cart.items()) {
                MenuItem snapshotItem = cartItem.getMenuItem();
                MenuItem liveItem = null;
                for (MenuItem m : liveMenu) {
                    if (m != null && m.getId() == snapshotItem.getId()) {
                        liveItem = m;
                        break;
                    }
                }
                if (liveItem == null) {
                    throw new IllegalArgumentException(
                            "Item '" + snapshotItem.getName() + "' was removed from the menu.");
                }
                if (!liveItem.isAvailable()) {
                    throw new IllegalArgumentException(
                            "Item '" + liveItem.getName() + "' is currently unavailable.");
                }
                if (Double.compare(liveItem.getPrice(), snapshotItem.getPrice()) != 0
                        || !Objects.equals(liveItem.getName(), snapshotItem.getName())) {
                    throw new IllegalStateException(
                            "Price or details for '" + liveItem.getName() + "' changed. Please update your cart.");
                }
                validatedItems.add(new OrderItem(liveItem, cartItem.getQuantity()));
            }

            lastCheckoutWarning = null;
            double[] destCoords = resolveDestinationCoordinates(customer, cleanAddress);
            double distance = calculateDeliveryDistance(customer, currentRestaurant, cleanAddress);

            Order createdOrder;
            if ("EXPRESS".equals(effectiveType)) {
                createdOrder = orders.createExpressOrder(
                        customer, currentRestaurant, validatedItems, distance, cleanAddress);
            } else if ("SCHEDULED".equals(effectiveType)) {
                createdOrder = orders.createScheduledOrder(
                        customer, currentRestaurant, validatedItems, distance, cleanAddress, scheduledTime);
            } else {
                createdOrder = orders.createOrder(
                        customer,
                        currentRestaurant,
                        validatedItems,
                        distance,
                        cleanAddress,
                        new NormalPricingStrategy());
            }

            boolean profileSyncPending = false;
            if (!cleanAddress.equals(customer.getAddress())) {
                boolean synced = tryUpdateCustomerProfileAfterCheckout(
                        customer, cleanAddress, destCoords, createdOrder);
                profileSyncPending = !synced;
            }

            completedSubmissions.put(
                    effectiveSubmissionId,
                    new SubmissionRecord(
                            effectiveSubmissionId,
                            normalizedUser,
                            currentFingerprint,
                            createdOrder,
                            destCoords,
                            profileSyncPending));
            return createdOrder;
        }
    }

    private boolean tryUpdateCustomerProfileAfterCheckout(
            User customer,
            String cleanAddress,
            double[] destCoords,
            Order createdOrder) {
        Double newLat = destCoords != null ? destCoords[0] : null;
        Double newLon = destCoords != null ? destCoords[1] : null;
        User draft = new User(
                customer.getUsername(),
                customer.getPassword(),
                customer.getRole(),
                customer.getFullName(),
                customer.getPhone(),
                newLat,
                newLon);
        draft.setAddress(cleanAddress);
        try {
            if (users != null) {
                users.updateUser(draft);
            }
            customer.setAddress(cleanAddress);
            customer.setLatitude(newLat);
            customer.setLongitude(newLon);
            return true;
        } catch (RuntimeException profileEx) {
            lastCheckoutWarning = "Order #" + createdOrder.getOrderID()
                    + " was placed successfully, but your default profile address could not be updated. "
                    + "You can update it in Profile settings.";
            LOGGER.log(Level.WARNING, lastCheckoutWarning, profileEx);
            return false;
        }
    }
    public List<Notification> notifications(User customer) {
        requireCustomer(customer);
        return orderRepository.notifications().findForRecipient(
                NotificationRepository.customerRecipient(customer.getUsername()));
    }

    public void markNotificationsRead(User customer, Collection<String> ids) {
        requireCustomer(customer);
        orderRepository.notifications().markRead(
                NotificationRepository.customerRecipient(customer.getUsername()), ids);
    }

    public Runnable watchNotifications(User customer, Runnable changed) {
        requireCustomer(customer);
        return orderRepository.notifications().subscribe(
                NotificationRepository.customerRecipient(customer.getUsername()), changed);
    }

}
