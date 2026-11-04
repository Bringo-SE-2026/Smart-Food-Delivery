package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;

import java.time.LocalDateTime;
import java.util.*;

public final class ShoppingCart {
    private static final double MAX_MONEY_AMOUNT = 1_000_000_000.0;

    public static double roundMoney(double value) {
        if (!Double.isFinite(value) || Math.abs(value) > MAX_MONEY_AMOUNT) {
            throw new IllegalArgumentException("Invalid or overflowing money amount");
        }
        return Math.round(value * 100.0) / 100.0;
    }

    public record Line(int itemId, String name, double unitPrice, int quantity) {
        public double total() {
            return roundMoney(unitPrice * quantity);
        }
    }

    public record Snapshot(Restaurant restaurant, List<OrderItem> items, String submissionId) {
        public Snapshot(Restaurant restaurant, List<OrderItem> items) {
            this(restaurant, items, UUID.randomUUID().toString());
        }

        public Snapshot {
            items = List.copyOf(items);
            if (submissionId == null || submissionId.isBlank()) {
                submissionId = UUID.randomUUID().toString();
            } else {
                submissionId = submissionId.trim();
            }
        }
    }

    private Restaurant restaurant;
    private final Map<Integer, Line> lines = new LinkedHashMap<>();
    private long mutationVersion = 0;
    private String currentSubmissionId;
    private String lastCheckoutContextKey;
    private Snapshot activeCheckoutSnapshot;

    private void onCartMutated() {
        mutationVersion++;
        invalidateCheckoutSubmission();
    }

    public synchronized void invalidateCheckoutSubmission() {
        currentSubmissionId = null;
        lastCheckoutContextKey = null;
        activeCheckoutSnapshot = null;
    }

    public synchronized String currentSubmissionId() {
        return currentSubmissionId;
    }

    public synchronized void add(Restaurant source, MenuItem item, int quantity) {
        if (source == null || !source.isOpen() || item == null || !item.isAvailable())
            throw new IllegalArgumentException("This item is not available.");
        if (quantity <= 0 || !Double.isFinite(item.getPrice()) || item.getPrice() <= 0)
            throw new IllegalArgumentException("Invalid price or quantity.");
        if (source.getMenu() == null
                || source.getMenu().stream().noneMatch(m -> m.getId() == item.getId()))
            throw new IllegalArgumentException("Item does not belong to this restaurant.");
        if (restaurant != null && restaurant.getId() != source.getId())
            throw new IllegalStateException(
                    "Your cart contains items from another restaurant. Clear it first to switch.");
        Line before = lines.get(item.getId());
        if (before != null
                && (Double.compare(before.unitPrice(), item.getPrice()) != 0
                        || !Objects.equals(before.name(), item.getName())))
            throw new IllegalStateException(
                    "This item changed. Remove it from your cart and add it again.");
        int count = Math.addExact(before == null ? 0 : before.quantity(), quantity);
        Math.addExact(totalQuantity(), quantity);
        roundMoney(item.getPrice() * count);
        lines.put(item.getId(), new Line(item.getId(), item.getName(), item.getPrice(), count));
        restaurant = source;
        onCartMutated();
    }

    public synchronized void setQuantity(int id, int quantity) {
        Line line = Objects.requireNonNull(lines.get(id), "Cart item not found");
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be positive.");
        Math.addExact(totalQuantity() - line.quantity(), quantity);
        roundMoney(line.unitPrice() * quantity);
        lines.put(id, new Line(id, line.name(), line.unitPrice(), quantity));
        onCartMutated();
    }

    public synchronized void remove(int id) {
        lines.remove(id);
        if (lines.isEmpty()) restaurant = null;
        onCartMutated();
    }

    public synchronized void clear() {
        lines.clear();
        restaurant = null;
        onCartMutated();
    }

    public synchronized boolean isEmpty() {
        return lines.isEmpty();
    }

    public synchronized Restaurant restaurant() {
        return restaurant;
    }

    public synchronized List<Line> lines() {
        return List.copyOf(lines.values());
    }

    public synchronized int totalQuantity() {
        return lines.values().stream().mapToInt(Line::quantity).reduce(0, Math::addExact);
    }

    public synchronized double subtotal() {
        double sum = 0.0;
        for (Line l : lines.values()) {
            sum += l.total();
            roundMoney(sum);
        }
        return roundMoney(sum);
    }

    public synchronized Snapshot checkoutSnapshot(String deliveryAddress) {
        return checkoutSnapshot(deliveryAddress, "Standard", null);
    }

    public synchronized Snapshot checkoutSnapshot(
            String deliveryAddress, String orderType, LocalDateTime scheduledTime) {
        if (isEmpty()) throw new IllegalStateException("Your cart is empty.");
        String cleanAddress = deliveryAddress == null ? "" : deliveryAddress.trim();
        String cleanType = (orderType == null || orderType.isBlank())
                ? "STANDARD"
                : orderType.trim().toUpperCase(Locale.ROOT);
        String schedKey = "SCHEDULED".equals(cleanType) && scheduledTime != null
                ? scheduledTime.toString()
                : "";
        String contextKey = mutationVersion + "|" + cleanAddress + "|" + cleanType + "|" + schedKey;
        if (activeCheckoutSnapshot == null
                || currentSubmissionId == null
                || !contextKey.equals(lastCheckoutContextKey)) {
            currentSubmissionId = UUID.randomUUID().toString();
            lastCheckoutContextKey = contextKey;
            activeCheckoutSnapshot = snapshot(currentSubmissionId);
        }
        return activeCheckoutSnapshot;
    }

    public synchronized Snapshot snapshot() {
        return snapshot(UUID.randomUUID().toString());
    }

    public synchronized Snapshot snapshot(String submissionId) {
        if (isEmpty()) throw new IllegalStateException("Your cart is empty.");
        Restaurant copy = new Restaurant(
                restaurant.getId(),
                restaurant.getName(),
                restaurant.isOpen(),
                restaurant.getCategory(),
                restaurant.getLatitude(),
                restaurant.getLongitude());
        List<OrderItem> items = new ArrayList<>();
        for (Line l : lines.values()) {
            MenuItem item = new MenuItem(l.itemId(), l.name(), l.unitPrice(), true);
            copy.addMenuItem(item);
            items.add(new OrderItem(item, l.quantity()));
        }
        return new Snapshot(copy, items, submissionId);
    }
}
