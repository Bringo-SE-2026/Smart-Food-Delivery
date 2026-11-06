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
        addItemForUser(user, restaurant, item, quantity, false);
    }

    public static synchronized void addItemForUser(
            User user,
            Restaurant restaurant,
            MenuItem item,
            int quantity,
            boolean replaceExistingCart) {
        if (user == null) {
            throw new IllegalArgumentException("Please sign in with a customer account.");
        }
        if (restaurant == null) {
            throw new IllegalArgumentException("Select a restaurant first.");
        }
        if (item == null) {
            throw new IllegalArgumentException("Select a menu item first.");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be at least 1.");
        }
        CustomerSession s = forUser(user);
        if (replaceExistingCart
                && !s.cart().isEmpty()
                && s.cart().restaurant() != null
                && s.cart().restaurant().getId() != restaurant.getId()) {
            s.cart().clear();
        }
        s.cart().add(restaurant, item, quantity);
        s.cartChanged();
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
