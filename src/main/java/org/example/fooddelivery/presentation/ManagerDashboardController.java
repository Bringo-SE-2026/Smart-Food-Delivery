package org.example.fooddelivery.presentation;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.domain.Restaurant;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

public class ManagerDashboardController extends ManagerPageController {
    @FXML private Label welcomeLabel, feedbackLabel;
    @FXML
    private Label pendingOrderCount,
            availableDriverCount,
            pendingCaption,
            driversCaption,
            totalOrdersStat,
            activeOrdersStat,
            openRestaurantsStat,
            revenueStat;
    @FXML private TextField searchField;
    @FXML private ToggleGroup statusGroup;
    @FXML private ToggleButton statusAll;
    @FXML private FlowPane dashboardOrderGrid;

    private List<Order> orders = List.of();
    private List<Restaurant> restaurants = List.of();
    private List<Driver> drivers = List.of();
    private boolean loading;

    private record DashboardSnapshot(
            List<Order> orders, List<Restaurant> restaurants, List<Driver> drivers) {}

    @Override
    protected void onSessionReady() {
        welcomeLabel.setText(welcomeMessage(session.user().getFullName()));
        handleRefresh();
    }

    static String welcomeMessage(String fullName) {
        if (fullName == null) return "Welcome back!";
        String normalized = fullName.replaceAll("(?U)\\s+", " ").strip();
        return normalized.isEmpty()
                ? "Welcome back!"
                : "Welcome back, " + normalized.split(" ", 2)[0] + "!";
    }

    @FXML
    public void handleRefresh() {
        if (loading || isMutating()) return;
        loading = true;
        feedbackLabel.setText("");
        read(
                () ->
                        new DashboardSnapshot(
                                session.services().listAllOrders(session.user()),
                                session.services().listAllRestaurants(session.user()),
                                session.services().listAllDrivers(session.user())),
                snapshot -> {
                    loading = false;
                    orders = List.copyOf(snapshot.orders());
                    restaurants = List.copyOf(snapshot.restaurants());
                    drivers = List.copyOf(snapshot.drivers());
                    updateStats();
                    applyFilters();
                },
                error -> {
                    loading = false;
                    feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.LOAD));
                });
    }

    private void updateStats() {
        long pending =
                orders.stream().filter(o -> o.getOrderStatus() == OrderStatus.PENDING).count();
        long active =
                orders.stream().filter(o -> MyOrdersController.active(o.getOrderStatus())).count();
        long openRest = restaurants.stream().filter(Restaurant::isOpen).count();
        long availDrivers = drivers.stream().filter(Driver::isAvailable).count();
        double revenue =
                orders.stream()
                        .filter(Order::isPaid)
                        .mapToDouble(Order::getFinalPrice)
                        .sum();

        pendingOrderCount.setText(Long.toString(pending));
        availableDriverCount.setText(Long.toString(availDrivers));
        pendingCaption.setText(pending == 1 ? "1 order awaiting action" : pending + " awaiting action");
        driversCaption.setText(
                availDrivers + " of " + drivers.size() + " drivers free");

        totalOrdersStat.setText(Integer.toString(orders.size()));
        activeOrdersStat.setText(Long.toString(active));
        openRestaurantsStat.setText(openRest + " / " + restaurants.size());
        revenueStat.setText(money(revenue));
    }

    @FXML
    public void handleSearch(ActionEvent event) {
        applyFilters();
    }

    @FXML
    public void filterByStatus(ActionEvent event) {
        if (statusGroup.getSelectedToggle() == null) {
            statusGroup.selectToggle(statusAll);
        }
        applyFilters();
    }

    private void applyFilters() {
        ToggleButton selectedToggle = (ToggleButton) statusGroup.getSelectedToggle();
        String filterText = selectedToggle == null ? "All" : selectedToggle.getText();
        String query =
                searchField.getText() == null
                        ? ""
                        : searchField.getText().trim().toLowerCase(Locale.ROOT);

        List<Order> filtered =
                orders.stream()
                        .filter(o -> matchesStatus(o.getOrderStatus(), filterText))
                        .filter(o -> matchesQuery(o, query))
                        .limit(8)
                        .toList();

        dashboardOrderGrid.getChildren().clear();
        for (Order order : filtered) {
            dashboardOrderGrid.getChildren().add(orderCard(order));
        }
        feedbackLabel.setText(
                filtered.isEmpty()
                        ? "No matching orders found for the current filter."
                        : "");
    }

    private static boolean matchesStatus(OrderStatus status, String filterText) {
        if (filterText == null || filterText.equalsIgnoreCase("All")) return true;
        if (filterText.equalsIgnoreCase("Preparing")) {
            return status == OrderStatus.CONFIRMED || status == OrderStatus.PREPARING;
        }
        return statusLabel(status).equalsIgnoreCase(filterText);
    }

    private static boolean matchesQuery(Order o, String q) {
        if (q.isEmpty()) return true;
        String idStr = "#" + o.getOrderID();
        String restName =
                o.getRestaurant() != null && o.getRestaurant().getName() != null
                        ? o.getRestaurant().getName().toLowerCase(Locale.ROOT)
                        : "";
        String custName =
                o.getCustomer() != null && o.getCustomer().getUsername() != null
                        ? o.getCustomer().getUsername().toLowerCase(Locale.ROOT)
                        : "";
        String statusStr = statusLabel(o.getOrderStatus()).toLowerCase(Locale.ROOT);
        return idStr.contains(q)
                || restName.contains(q)
                || custName.contains(q)
                || statusStr.contains(q);
    }

    private VBox orderCard(Order order) {
        VBox card = new VBox(10);
        card.setPrefWidth(300);
        card.setMinWidth(260);
        card.setMaxWidth(300);
        card.getStyleClass().add("restaurant-card");

        StackPane symbol = new StackPane(new UiIcon("orders", 22));
        symbol.getStyleClass().add("restaurant-symbol");

        String restName =
                order.getRestaurant() != null ? order.getRestaurant().getName() : "Restaurant";
        Label title = new Label("Order #" + order.getOrderID() + " · " + restName);
        title.setWrapText(true);
        title.setMaxWidth(Double.MAX_VALUE);
        title.setMinWidth(0);
        title.getStyleClass().add("item-heading");

        String customerText =
                order.getCustomer() != null ? order.getCustomer().getUsername() : "Customer";
        Label sub = new Label("Customer: " + customerText + " · " + money(order.getFinalPrice()));
        sub.getStyleClass().add("muted");

        VBox info = new VBox(4, title, sub);
        info.setMinWidth(0);
        HBox.setHgrow(info, Priority.ALWAYS);

        Label badge = new Label(statusLabel(order.getOrderStatus()));
        styleStatusBadge(badge, order.getOrderStatus());

        HBox top = new HBox(12, symbol, info, badge);
        top.setAlignment(Pos.CENTER_LEFT);

        String driverInfo =
                order.getDriver() == null
                        ? "Driver: Unassigned"
                        : "Driver: " + order.getDriver().getDriverName();
        String paymentInfo = order.isPaid() ? "Paid" : "Unpaid (Cash)";
        Label meta = new Label(driverInfo + "  •  " + paymentInfo);
        meta.getStyleClass().add("availability-label");
        meta.setMaxWidth(Double.MAX_VALUE);

        Button manageBtn = new Button("Manage Order");
        manageBtn.setId("manageOrder-" + order.getOrderID());
        manageBtn.getStyleClass().add("menu-button");
        manageBtn.setMaxWidth(Double.MAX_VALUE);
        manageBtn.setOnAction(
                e -> {
                    try {
                        ManagerNavigation.openOrder(manageBtn, session, order.getOrderID());
                    } catch (IOException ex) {
                        ManagerNavigation.showError(
                                manageBtn, "Could not open Orders & Dispatch.");
                    }
                });

        card.getChildren().addAll(top, meta, manageBtn);
        return card;
    }
}
