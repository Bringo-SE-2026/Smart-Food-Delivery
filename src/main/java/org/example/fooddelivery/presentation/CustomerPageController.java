package org.example.fooddelivery.presentation;

import javafx.concurrent.Task;
import javafx.event.*;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.stage.*;

import org.example.fooddelivery.domain.User;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public abstract class CustomerPageController implements UserAwareController {
    @FXML protected Label cartCount;
    @FXML private CustomerSidebar sidebar;
    @FXML private NotificationBell notificationBell;
    protected CustomerSession session;
    private final List<Task<?>> reads = new ArrayList<>();
    private boolean active;
    private boolean mutating;

    public final void setSession(CustomerSession session) {
        this.session = Objects.requireNonNull(session);
        active = true;
        session.startNotifications();
        if (notificationBell != null)
            notificationBell.bind(session, () -> navigate(notificationBell, "Notifications.fxml"));
        if (cartCount != null) {
            cartCount.textProperty().bind(session.cartCountProperty().asString());
            cartCount.visibleProperty().bind(session.cartCountProperty().greaterThan(0));
        }
        if (sidebar != null)
            sidebar.bind(
                    session, this::navigate, node -> handleLogout(new ActionEvent(node, node)));
        onSessionReady();
    }

    @Override
    public final void setCurrentUser(User user) {
        setSession(new CustomerSession(user));
    }

    protected abstract void onSessionReady();

    final void setActivePage(String file) {
        if (sidebar != null) sidebar.setActivePage(file);
    }

    public void dispose() {
        if (sidebar != null) sidebar.dispose();
        if (notificationBell != null) notificationBell.dispose();
        active = false;
        for (Task<?> task : List.copyOf(reads)) task.cancel();
        reads.clear();
        if (cartCount != null) {
            cartCount.textProperty().unbind();
            cartCount.visibleProperty().unbind();
        }
    }

    public final boolean isMutating() {
        return mutating;
    }

    protected final <T> void read(Callable<T> work, Consumer<T> done, Consumer<Throwable> failed) {
        Task<T> task =
                new Task<>() {
                    @Override
                    protected T call() throws Exception {
                        return work.call();
                    }
                };
        reads.add(task);
        task.setOnSucceeded(
                e -> {
                    reads.remove(task);
                    if (active && (session == null || !session.isClosed())) done.accept(task.getValue());
                });
        task.setOnFailed(
                e -> {
                    reads.remove(task);
                    if (active && (session == null || !session.isClosed())) failed.accept(task.getException());
                });
        task.setOnCancelled(e -> reads.remove(task));
        start(task);
    }

    protected final <T> void mutate(
            Node source, Callable<T> work, Consumer<T> done, Consumer<Throwable> failed) {
        if (mutating) return;
        mutating = true;
        Node root = source != null && source.getScene() != null ? source.getScene().getRoot() : null;
        if (root != null) root.setDisable(true);
        Window window = source != null && source.getScene() != null ? source.getScene().getWindow() : null;
        EventHandler<WindowEvent> guard = Event::consume;
        if (window != null) window.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, guard);
        Task<T> task =
                new Task<>() {
                    @Override
                    protected T call() throws Exception {
                        return work.call();
                    }
                };
        Runnable unlock =
                () -> {
                    mutating = false;
                    if (root != null) root.setDisable(false);
                    if (window != null) window.removeEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, guard);
                };
        task.setOnSucceeded(
                e -> {
                    unlock.run();
                    if (active && (session == null || !session.isClosed())) done.accept(task.getValue());
                });
        task.setOnFailed(
                e -> {
                    unlock.run();
                    if (active && (session == null || !session.isClosed())) failed.accept(task.getException());
                });
        start(task);
    }

    private static void start(Task<?> task) {
        Thread t = new Thread(task, "bringo-customer-io");
        t.setDaemon(true);
        t.start();
    }

    protected void navigate(Node source, String file) {
        if (mutating) return;
        try {
            CustomerNavigation.open(source, file, session);
        } catch (IOException e) {
            CustomerNavigation.showError(source, "Could not open this screen. Please try again.");
        }
    }

    @FXML
    protected void handleHome(ActionEvent e) {
        navigate((Node) e.getSource(), "BringoHome.fxml");
    }

    @FXML
    protected void handleRestaurants(ActionEvent e) {
        navigate((Node) e.getSource(), "Restaurants.fxml");
    }

    @FXML
    protected void handleMyOrders(ActionEvent e) {
        navigate((Node) e.getSource(), "MyOrders.fxml");
    }

    @FXML
    protected void handleCart(ActionEvent e) {
        navigate((Node) e.getSource(), "Cart.fxml");
    }

    @FXML
    protected void handleProfile(ActionEvent e) {
        navigate((Node) e.getSource(), "Profile.fxml");
    }

    @FXML
    protected void handleLogout(ActionEvent e) {
        if (mutating) return;
        try {
            CustomerNavigation.logout((Node) e.getSource());
        } catch (IOException ex) {
            CustomerNavigation.showError((Node) e.getSource(), "Could not open sign in.");
        }
    }

    protected static String money(double value) {
        return String.format(Locale.US, "$%.2f", value);
    }

    protected static String errorMessage(Throwable error) {
        return UserErrorMessages.message(error);
    }
    protected static String errorMessage(Throwable error, UserErrorMessages.Operation operation) {
        return UserErrorMessages.message(error, operation);
    }
}
