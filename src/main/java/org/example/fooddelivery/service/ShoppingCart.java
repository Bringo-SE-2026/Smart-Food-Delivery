package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;

import java.util.*;

public final class ShoppingCart {
    public static double roundMoney(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Invalid money amount");
        return Math.round(value * 100.0) / 100.0;
    }

    public record Line(int itemId, String name, double unitPrice, int quantity, MenuItem menuItemRef) {
        public Line(int itemId, String name, double unitPrice, int quantity) {
            this(itemId, name, unitPrice, quantity, null);
        }

        public double total() {
            return roundMoney(unitPrice * quantity);
        }
    }

    public record Snapshot(Restaurant restaurant, List<OrderItem> items) {
        public Snapshot {
            items = List.copyOf(items);
        }
    }

    private Restaurant restaurant;
    private final Map<Integer, Line> lines = new LinkedHashMap<>();

    public void add(Restaurant source, MenuItem item, int quantity) {
        if (source == null || !source.isOpen() || item == null || !item.isAvailable())
            throw new IllegalArgumentException("This item is not available.");
        if (quantity <= 0 || !Double.isFinite(item.getPrice()) || item.getPrice() < 0)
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
        lines.put(item.getId(), new Line(item.getId(), item.getName(), item.getPrice(), count, item));
        restaurant = source;
    }

    public void setQuantity(int id, int quantity) {
        Line line = Objects.requireNonNull(lines.get(id), "Cart item not found");
        if (quantity <= 0) throw new IllegalArgumentException("Quantity must be positive.");
        Math.addExact(totalQuantity() - line.quantity(), quantity);
        roundMoney(line.unitPrice() * quantity);
        lines.put(id, new Line(id, line.name(), line.unitPrice(), quantity, line.menuItemRef()));
    }

    public void remove(int id) {
        lines.remove(id);
        if (lines.isEmpty()) restaurant = null;
    }

    public void clear() {
        lines.clear();
        restaurant = null;
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    public Restaurant restaurant() {
        return restaurant;
    }

    public List<Line> lines() {
        return List.copyOf(lines.values());
    }

    public int totalQuantity() {
        return lines.values().stream().mapToInt(Line::quantity).reduce(0, Math::addExact);
    }

    public double subtotal() {
        return roundMoney(
                lines.values().stream().mapToDouble(l -> l.unitPrice() * l.quantity()).sum());
    }

    public Snapshot snapshot() {
        if (isEmpty()) throw new IllegalStateException("Your cart is empty.");
        Restaurant copy =
                new Restaurant(
                        restaurant.getId(),
                        restaurant.getName(),
                        restaurant.isOpen(),
                        restaurant.getLatitude(),
                        restaurant.getLongitude());
        copy.setCategory(restaurant.getCategory());
        List<OrderItem> items = new ArrayList<>();
        for (Line l : lines.values()) {
            MenuItem liveItem = null;
            if (restaurant.getMenu() != null) {
                for (MenuItem m : restaurant.getMenu()) {
                    if (m != null && m.getId() == l.itemId()) {
                        liveItem = m;
                        break;
                    }
                }
            }
            boolean currentlyAvailable = liveItem != null && liveItem.isAvailable();
            double currentPrice = liveItem != null ? liveItem.getPrice() : l.unitPrice();
            String currentName = liveItem != null ? liveItem.getName() : l.name();
            MenuItem item = new MenuItem(l.itemId(), currentName, currentPrice, currentlyAvailable);
            copy.addMenuItem(item);
            items.add(new OrderItem(item, l.quantity()));
        }
        return new Snapshot(copy, items);
    }
}
