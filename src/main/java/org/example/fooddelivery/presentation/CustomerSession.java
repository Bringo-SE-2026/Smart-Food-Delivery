package org.example.fooddelivery.presentation;

import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.service.CustomerServices;
import org.example.fooddelivery.service.ShoppingCart;

public final class CustomerSession {
    private static CustomerSession activeSession;

    public static synchronized CustomerSession forUser(User user) {
        if (user == null) return activeSession;
        if (activeSession == null || activeSession.isClosed() || activeSession.user() != user) {
            activeSession = new CustomerSession(user);
        }
        return activeSession;
    }

    public static synchronized void addItemForUser(
            User user, Restaurant restaurant, MenuItem item, int quantity) {
        if (user == null || restaurant == null || item == null || quantity <= 0) return;
        try {
            CustomerSession s = forUser(user);
            if (!s.cart().isEmpty()
                    && s.cart().restaurant() != null
                    && s.cart().restaurant().getId() != restaurant.getId()) {
                s.cart().clear();
            }
            if (restaurant.getMenu() == null
                    || restaurant.getMenu().stream().noneMatch(m -> m.getId() == item.getId())) {
                restaurant.addMenuItem(item);
            }
            s.cart().add(restaurant, item, quantity);
            s.cartChanged();
        } catch (RuntimeException ignored) {
        }
    }

    public static synchronized void clearForUser(User user) {
        if (activeSession != null && (user == null || activeSession.user() == user)) {
            activeSession.cart().clear();
            activeSession.cartChanged();
        }
    }

    private final User user;
    private final CustomerServices services;
    private final ShoppingCart cart = new ShoppingCart();
    private final ReadOnlyIntegerWrapper cartCount = new ReadOnlyIntegerWrapper();
    private boolean closed;

    public CustomerSession(User user) {
        this(user, new CustomerServices());
    }

    public CustomerSession(User user, CustomerServices services) {
        CustomerServices.requireCustomer(user);
        this.user = user;
        this.services = services;
    }

    public User user() {
        return user;
    }

    public CustomerServices services() {
        return services;
    }

    public ShoppingCart cart() {
        if (closed) throw new IllegalStateException("Session closed");
        return cart;
    }

    public ReadOnlyIntegerProperty cartCountProperty() {
        return cartCount.getReadOnlyProperty();
    }

    public void cartChanged() {
        cartCount.set(cart.totalQuantity());
    }

    public boolean isClosed() {
        return closed;
    }

    public void close() {
        cart.clear();
        cartCount.set(0);
        closed = true;
    }
}
