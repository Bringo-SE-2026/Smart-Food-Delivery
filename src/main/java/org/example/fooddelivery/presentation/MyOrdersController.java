package org.example.fooddelivery.presentation;

import javafx.fxml.FXML;
import javafx.geometry.NodeOrientation;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.domain.Order;

import java.text.Bidi;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class MyOrdersController extends CustomerPageController {
    @FXML private ListView<Order> ordersList;
    @FXML private ComboBox<String> statusFilter;
    @FXML private Label totalOrdersValue, activeOrdersValue, deliveredOrdersValue, feedbackLabel;
    @FXML
    private Label detailTitle,
            detailRestaurant,
            detailStatus,
            detailDriver,
            detailAddress,
            detailPayment,
            detailType;
    @FXML private Label subtotalValue, deliveryValue, totalValue, emptyDetailLabel;
    @FXML private VBox orderDetail, orderItems;
    @FXML private Button cancelOrderButton;
    private List<Order> orders = List.of();
    private boolean loading, cancellationArmed;
    private Integer preferredId;

    @FXML
    private void initialize() {
        statusFilter.getItems().setAll("All orders", "Active", "Delivered", "Cancelled");
        statusFilter.setValue("All orders");
        statusFilter.valueProperty().addListener((o, a, b) -> filter());
        ordersList.setPlaceholder(new Label("No orders to show"));
        ordersList.setCellFactory(
                list ->
                        new ListCell<>() {
                            @Override
                            protected void updateItem(Order order, boolean empty) {
                                super.updateItem(order, empty);
                                setText(null);
                                if (empty || order == null) {
                                    setGraphic(null);
                                    return;
                                }
                                Label number = new Label("#" + order.getOrderID());
                                number.getStyleClass().add("order-number");
                                Label badge = new Label(status(order.getOrderStatus()));
                                styleStatus(badge, order.getOrderStatus());
                                Region gap = new Region();
                                HBox.setHgrow(gap, Priority.ALWAYS);
                                HBox top = new HBox(8, number, gap, badge);
                                top.setAlignment(Pos.CENTER_LEFT);
                                Label restaurant = new Label(order.getRestaurant().getName());
                                restaurant.setWrapText(true);
                                restaurant.setMinWidth(0);
                                restaurant.setMaxWidth(Double.MAX_VALUE);
                                restaurant.getStyleClass().add("order-card-restaurant");
                                int count =
                                        order.getOrderItemList().stream()
                                                .mapToInt(OrderItem::getQuantity)
                                                .sum();
                                Label meta = new Label(count + (count == 1 ? " item" : " items"));
                                meta.getStyleClass().add("order-card-meta");
                                Label total = new Label(money(order.getFinalPrice()));
                                total.getStyleClass().add("order-card-price");
                                Region spacer = new Region();
                                HBox.setHgrow(spacer, Priority.ALWAYS);
                                HBox bottom = new HBox(8, meta, spacer, total);
                                bottom.setAlignment(Pos.CENTER_LEFT);
                                VBox card = new VBox(13, top, restaurant, bottom);
                                card.getStyleClass().add("order-card");
                                card.prefWidthProperty().bind(widthProperty().subtract(12));
                                card.setMinWidth(0);
                                setGraphic(card);
                            }
                        });
        ordersList.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> details(b));
    }

    @Override
    protected void onSessionReady() {
        details(null);
        handleRefresh();
    }

    public void showPlacedOrder(int id) {
        preferredId = id;
        feedbackLabel.setText("Order #" + id + " placed successfully.");
        if (!loading) filter();
    }

    public void showPlacedOrder(int id, String warning) {
        showPlacedOrder(id);
        if (warning != null && !warning.isBlank()) feedbackLabel.setText(warning);
    }

    @FXML
    public void handleRefresh() {
        if (loading || isMutating()) return;
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected != null) preferredId = selected.getOrderID();
        loading = true;
        cancelOrderButton.setDisable(true);
        feedbackLabel.setText("");
        read(
                () -> session.services().customerOrders().list(session.user()),
                result -> {
                    loading = false;
                    orders = List.copyOf(result);
                    stats();
                    filter();
                    if (!feedbackLabel.getText().contains("placed successfully"))
                        feedbackLabel.setText(
                                orders.isEmpty()
                                        ? "No orders yet. Browse restaurants to get started."
                                        : "");
                },
                error -> {
                    loading = false;
                    orders = List.of();
                    stats();
                    filter();
                    feedbackLabel.setText(errorMessage(error));
                });
    }

    private void stats() {
        totalOrdersValue.setText(Integer.toString(orders.size()));
        activeOrdersValue.setText(
                Long.toString(orders.stream().filter(o -> active(o.getOrderStatus())).count()));
        deliveredOrdersValue.setText(
                Long.toString(
                        orders.stream()
                                .filter(o -> o.getOrderStatus() == OrderStatus.DELIVERED)
                                .count()));
    }

    private void filter() {
        String selection = statusFilter.getValue();
        List<Order> visible =
                orders.stream()
                        .filter(
                                o ->
                                        switch (selection) {
                                            case "Active" -> active(o.getOrderStatus());
                                            case "Delivered" ->
                                                    o.getOrderStatus() == OrderStatus.DELIVERED;
                                            case "Cancelled" ->
                                                    o.getOrderStatus() == OrderStatus.CANCELLED;
                                            default -> true;
                                        })
                        .toList();
        Integer id = preferredId;
        if (id == null && ordersList.getSelectionModel().getSelectedItem() != null)
            id = ordersList.getSelectionModel().getSelectedItem().getOrderID();
        ordersList.getItems().setAll(visible);
        Order chosen = null;
        for (Order order : visible) if (Objects.equals(id, order.getOrderID())) chosen = order;
        if (chosen != null) ordersList.getSelectionModel().select(chosen);
        else if (!visible.isEmpty()) ordersList.getSelectionModel().selectFirst();
        else details(null);
        if (!loading) preferredId = null;
    }

    private void details(Order order) {
        cancellationArmed = false;
        cancelOrderButton.setText("Cancel order");
        orderDetail.setVisible(order != null);
        orderDetail.setManaged(order != null);
        emptyDetailLabel.setVisible(order == null);
        emptyDetailLabel.setManaged(order == null);
        if (order == null) {
            cancelOrderButton.setVisible(false);
            cancelOrderButton.setManaged(false);
            return;
        }
        detailTitle.setText("Order #" + order.getOrderID());
        detailRestaurant.setText(order.getRestaurant().getName());
        detailStatus.setText(status(order.getOrderStatus()));
        styleStatus(detailStatus, order.getOrderStatus());
        detailType.setText(
                order instanceof ScheduledOrder s
                        ? "Scheduled · "
                                + s.getScheduledDeliveryTime()
                                        .format(
                                                DateTimeFormatter.ofPattern(
                                                        "dd MMM yyyy, HH:mm",
                                                        Locale.ENGLISH))
                        : order instanceof ExpressOrder ? "Express delivery" : "Standard delivery");
        orderItems.getChildren().clear();
        for (OrderItem item : order.getOrderItemList()) {
            Label quantity = new Label(Integer.toString(item.getQuantity()));
            quantity.getStyleClass().add("quantity-tag");
            quantity.setMinWidth(Region.USE_PREF_SIZE);
            Label name = new Label(item.getMenuItem().getName());
            name.setWrapText(true);
            name.setMinWidth(0);
            name.setMaxWidth(Double.MAX_VALUE);
            name.getStyleClass().add("receipt-item-name");
            HBox.setHgrow(name, Priority.ALWAYS);
            Label value = new Label(money(item.getMenuItem().getPrice() * item.getQuantity()));
            value.getStyleClass().add("receipt-item-price");
            value.setMinWidth(Region.USE_PREF_SIZE);
            HBox row = new HBox(10, quantity, name, value);
            row.setAlignment(Pos.TOP_LEFT);
            orderItems.getChildren().add(row);
        }
        subtotalValue.setText(money(order.getTotalPrice()));
        double baseFee = Math.max(0.0, order.getDeliveryDistance() * 1.5 + (order instanceof ExpressOrder exp ? exp.getExpressFee() : 0.0));
        double diff = order.getFinalPrice() - (order.getTotalPrice() + baseFee);
        deliveryValue.setText(Math.abs(diff) < 0.005 ? money(baseFee) : money(baseFee) + (diff < 0 ? " (Promo -" + money(Math.abs(diff)) + ")" : " (Peak +" + money(diff) + ")"));
        totalValue.setText(money(order.getFinalPrice()));
        detailAddress.setText(order.getDeliveryAddress());
        detailAddress.setNodeOrientation(
                new Bidi(
                                        order.getDeliveryAddress(),
                                        Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
                                .baseIsLeftToRight()
                        ? NodeOrientation.LEFT_TO_RIGHT
                        : NodeOrientation.RIGHT_TO_LEFT);
        detailDriver.setText(
                order.getDriver() == null ? "Not assigned yet" : order.getDriver().getDriverName());
        detailPayment.setText(
                order.isPaid() ? "Paid · cash collected" : "Unpaid · cash on delivery");
        boolean pending = order.getOrderStatus() == OrderStatus.PENDING;
        cancelOrderButton.setVisible(pending);
        cancelOrderButton.setManaged(pending);
        cancelOrderButton.setDisable(loading);
    }

    @FXML
    private void handleCancelOrder() {
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected == null || isMutating() || loading) return;
        if (!cancellationArmed) {
            cancellationArmed = true;
            cancelOrderButton.setText("Confirm cancellation");
            feedbackLabel.setText(
                    "Cancel order #"
                            + selected.getOrderID()
                            + "? Click Confirm cancellation to continue.");
            return;
        }
        int id = selected.getOrderID();
        feedbackLabel.setText("");
        mutate(
                cancelOrderButton,
                () -> session.services().customerOrders().cancel(session.user(), id),
                saved -> {
                    orders = orders.stream().map(o -> o.getOrderID() == id ? saved : o).toList();
                    preferredId = id;
                    stats();
                    filter();
                    feedbackLabel.setText("Order #" + id + " cancelled.");
                },
                error -> {
                    cancellationArmed = false;
                    cancelOrderButton.setText("Cancel order");
                    cancelOrderButton.setDisable(true);
                    feedbackLabel.setText(errorMessage(error));
                });
    }

    public static boolean active(OrderStatus status) {
        return status != OrderStatus.CANCELLED && status != OrderStatus.DELIVERED;
    }

    private static void styleStatus(Label label, OrderStatus status) {
        label.getStyleClass()
                .removeAll(
                        "status-badge", "status-cancelled", "status-delivered", "status-progress");
        label.getStyleClass().add("status-badge");
        if (status == OrderStatus.CANCELLED) label.getStyleClass().add("status-cancelled");
        else if (status == OrderStatus.DELIVERED) label.getStyleClass().add("status-delivered");
        else if (status != OrderStatus.PENDING) label.getStyleClass().add("status-progress");
    }

    private static String status(OrderStatus status) {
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
}
