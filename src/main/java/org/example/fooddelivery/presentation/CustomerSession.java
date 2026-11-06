package org.example.fooddelivery.presentation;

import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.service.CustomerServices;
import org.example.fooddelivery.service.ShoppingCart;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import org.example.fooddelivery.domain.Notification;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class CustomerSession {
    private static CustomerSession activeSession;

    public static synchronized CustomerSession forUser(User user) {
        if (user == null) return activeSession;
        if (activeSession == null || activeSession.isClosed() || activeSession.user() != user) {
            if (activeSession != null) activeSession.close();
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

    private volatile boolean closed;
    private final ObservableList<Notification> notifications = FXCollections.observableArrayList();
    private final ObservableList<Notification> notificationView = FXCollections.unmodifiableObservableList(notifications);
    private final ReadOnlyIntegerWrapper unreadCount = new ReadOnlyIntegerWrapper();
    private final ReadOnlyStringWrapper notificationError = new ReadOnlyStringWrapper("");
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private ScheduledExecutorService notificationWorker;
    private Runnable unsubscribe = () -> {};

    public static synchronized void closeActive() {
        if (activeSession != null) activeSession.close();
        activeSession = null;
    }

    public ObservableList<Notification> notifications() {
        return notificationView;
    }

    public ReadOnlyIntegerProperty unreadCountProperty() {
        return unreadCount.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty notificationErrorProperty() {
        return notificationError.getReadOnlyProperty();
    }

    public void startNotifications() {
        if (closed || notificationWorker != null) return;
        notificationWorker = Executors.newSingleThreadScheduledExecutor(work -> {
            Thread thread = new Thread(work, "bringo-notifications");
            thread.setDaemon(true);
            return thread;
        });
        unsubscribe = services.watchNotifications(user, this::requestNotificationRefresh);
        notificationWorker.scheduleWithFixedDelay(this::loadNotifications, 0, 2, TimeUnit.SECONDS);
    }

    private void requestNotificationRefresh() {
        if (closed || !refreshQueued.compareAndSet(false, true)) return;
        try {
            notificationWorker.execute(() -> {
                refreshQueued.set(false);
                loadNotifications();
            });
        } catch (RejectedExecutionException ignored) {
            refreshQueued.set(false);
        }
    }

    private void loadNotifications() {
        if (closed) return;
        try {
            List<Notification> latest = services.notifications(user);
            Platform.runLater(() -> {
                if (closed) return;
                if (!notifications.equals(latest)) notifications.setAll(latest);
                unreadCount.set((int) latest.stream().filter(n -> !n.read()).count());
                notificationError.set("");
            });
        } catch (RuntimeException ex) {
            Platform.runLater(() -> {
                if (!closed) notificationError.set("Notifications are temporarily unavailable. Retrying automatically...");
            });
        }
    }

    public void markNotificationsRead(List<String> ids) {
        if (closed || ids.isEmpty()) return;
        List<String> selected = List.copyOf(ids);
        startNotifications();
        try {
            notificationWorker.execute(() -> {
                try {
                    services.markNotificationsRead(user, selected);
                    loadNotifications();
                } catch (RuntimeException ex) {
                    Platform.runLater(() -> {
                        if (!closed) notificationError.set("Could not mark notifications as read. Please try again.");
                    });
                }
            });
        } catch (RejectedExecutionException ignored) {
        }
    }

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
        if (closed) return;
        closed = true;
        unsubscribe.run();
        if (notificationWorker != null) notificationWorker.shutdownNow();
        notifications.clear();
        unreadCount.set(0);
        cart.clear();
        cartCount.set(0);
    }
}
