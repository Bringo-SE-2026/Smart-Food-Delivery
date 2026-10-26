package org.example.fooddelivery.presentation;

import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.event.Event;
import javafx.event.EventHandler;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.domain.User;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public abstract class ManagerPageController implements UserAwareController {
    @FXML protected ManagerSidebar sidebar;
    protected ManagerSession session;
    private final List<Task<?>> reads = new ArrayList<>();
    private boolean active;
    private boolean mutating;

    public final void setSession(ManagerSession session) {
        this.session = Objects.requireNonNull(session);
        active = true;
        if (sidebar != null) {
            sidebar.bind(
                    session, this::navigate, node -> handleLogout(new ActionEvent(node, node)));
        }
        onSessionReady();
    }

    @Override
    public final void setCurrentUser(User user) {
        setSession(new ManagerSession(user));
    }

    protected abstract void onSessionReady();

    final void setActivePage(String file) {
        if (sidebar != null) sidebar.setActivePage(file);
    }

    public void dispose() {
        if (sidebar != null) sidebar.dispose();
        active = false;
        for (Task<?> task : List.copyOf(reads)) task.cancel();
        reads.clear();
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
                    if (active && !session.isClosed()) done.accept(task.getValue());
                });
        task.setOnFailed(
                e -> {
                    reads.remove(task);
                    if (active && !session.isClosed()) failed.accept(task.getException());
                });
        task.setOnCancelled(e -> reads.remove(task));
        start(task);
    }

    protected final <T> void mutate(
            Node source, Callable<T> work, Consumer<T> done, Consumer<Throwable> failed) {
        if (mutating) return;
        mutating = true;
        Node root = source.getScene().getRoot();
        root.setDisable(true);
        Window window = source.getScene().getWindow();
        EventHandler<WindowEvent> guard = Event::consume;
        window.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, guard);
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
                    root.setDisable(false);
                    window.removeEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, guard);
                };
        task.setOnSucceeded(
                e -> {
                    unlock.run();
                    if (active && !session.isClosed()) done.accept(task.getValue());
                });
        task.setOnFailed(
                e -> {
                    unlock.run();
                    if (active && !session.isClosed()) failed.accept(task.getException());
                });
        start(task);
    }

    private static void start(Task<?> task) {
        Thread t = new Thread(task, "bringo-manager-io");
        t.setDaemon(true);
        t.start();
    }

    protected void navigate(Node source, String file) {
        if (mutating) return;
        try {
            ManagerNavigation.open(source, file, session);
        } catch (IOException e) {
            ManagerNavigation.showError(source, "Could not open this screen. Please try again.");
        }
    }

    @FXML
    protected void handleDashboard(ActionEvent e) {
        navigate((Node) e.getSource(), "manager_dashboard.fxml");
    }

    @FXML
    protected void handleOrders(ActionEvent e) {
        navigate((Node) e.getSource(), "ManagerOrders.fxml");
    }

    @FXML
    protected void handleRestaurants(ActionEvent e) {
        navigate((Node) e.getSource(), "ManagerRestaurants.fxml");
    }

    @FXML
    protected void handleDrivers(ActionEvent e) {
        navigate((Node) e.getSource(), "ManagerDrivers.fxml");
    }

    @FXML
    protected void handleProfile(ActionEvent e) {
        navigate((Node) e.getSource(), "ManagerProfile.fxml");
    }

    @FXML
    protected void handleLogout(ActionEvent e) {
        if (mutating) return;
        try {
            ManagerNavigation.logout((Node) e.getSource());
        } catch (IOException ex) {
            ManagerNavigation.showError((Node) e.getSource(), "Could not open sign in.");
        }
    }

    protected static String money(double value) {
        return String.format(Locale.US, "$%.2f", value);
    }

    protected static String errorMessage(Throwable error) {
        if (error instanceof IllegalArgumentException
                || error instanceof IllegalStateException
                || error instanceof SecurityException
                || error instanceof NoSuchElementException) return error.getMessage();
        return "Could not complete this action. Please try again.";
    }

    public static String statusLabel(OrderStatus status) {
        if (status == null) return "Pending";
        return switch (status) {
            case PENDING -> "Pending";
            case CONFIRMED -> "Confirmed";
            case PREPARING -> "Preparing";
            case READY -> "Ready";
            case OUT_FOR_DELIVERY -> "Out for delivery";
            case DELIVERED -> "Delivered";
            case CANCELLED -> "Cancelled";
        };
    }

    public static void styleStatusBadge(Label label, OrderStatus status) {
        label.getStyleClass()
                .removeAll(
                        "status-badge", "status-cancelled", "status-delivered", "status-progress");
        label.getStyleClass().add("status-badge");
        if (status == OrderStatus.CANCELLED) label.getStyleClass().add("status-cancelled");
        else if (status == OrderStatus.DELIVERED) label.getStyleClass().add("status-delivered");
        else if (status != OrderStatus.PENDING) label.getStyleClass().add("status-progress");
    }
}
