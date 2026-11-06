package org.example.fooddelivery.presentation;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.example.fooddelivery.domain.ExpressOrder;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderItem;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.domain.ScheduledOrder;
import org.example.fooddelivery.service.strategy.DriverSelectionStrategy;
import org.example.fooddelivery.service.strategy.ExpressPricingStrategy;
import org.example.fooddelivery.service.strategy.FastestDriverStrategy;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.service.strategy.PeakHourPricingStrategy;
import org.example.fooddelivery.service.strategy.PricingStrategy;
import org.example.fooddelivery.service.strategy.PromotionalPricingStrategy;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class ManagerOrdersController extends ManagerPageController implements OrderSelectionTarget {
    @FXML private ListView<Order> ordersList;
    @FXML private ComboBox<String> statusFilter, pricingStrategyCombo, driverStrategyCombo;
    @FXML private TextField searchOrderField, paymentAmountField;
    @FXML
    private Label totalOrdersValue,
            pendingOrdersValue,
            activeOrdersValue,
            deliveredOrdersValue,
            feedbackLabel;
    @FXML
    private Label detailTitle,
            detailType,
            detailStatus,
            detailRestaurant,
            detailCustomer,
            subtotalValue,
            deliveryValue,
            adjustmentLabel,
            adjustmentValue,
            totalValue,
            detailAddress,
            detailDistance,
            detailDriver,
            detailPayment,
            emptyDetailLabel;
    @FXML private HBox adjustmentRow;
    @FXML private VBox orderDetail, orderItems;
    @FXML
    private Button applyPricingButton,
            assignDriverButton,
            recordPaymentButton,
            advanceStatusButton,
            cancelOrderButton;

    private List<Order> orders = List.of();
    private boolean loading;
    private Integer preferredOrderId;

    @FXML
    private void initialize() {
        cancelOrderButton.setDisable(true);
        advanceStatusButton.setDisable(true);
        statusFilter.setItems(
                FXCollections.observableArrayList(
                        "All orders",
                        "Pending",
                        "Confirmed",
                        "Preparing",
                        "Ready",
                        "Out for delivery",
                        "Delivered",
                        "Cancelled"));
        statusFilter.setValue("All orders");
        statusFilter.valueProperty().addListener((o, a, b) -> applyFilters());
        searchOrderField.textProperty().addListener((o, a, b) -> applyFilters());

        pricingStrategyCombo.setItems(
                FXCollections.observableArrayList(
                        "Normal Pricing",
                        "Peak-Hour Pricing (+20%)",
                        "Promotional Pricing (-15%)",
                        "Express Pricing (+$5.00)"));
        pricingStrategyCombo.setValue("Normal Pricing");

        driverStrategyCombo.setItems(
                FXCollections.observableArrayList("Nearest Driver", "Fastest Driver"));
        driverStrategyCombo.setValue("Nearest Driver");

        ordersList.setPlaceholder(new Label("No orders match the current filter"));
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
                                Label badge = new Label(statusLabel(order.getOrderStatus()));
                                styleStatusBadge(badge, order.getOrderStatus());
                                Region gap = new Region();
                                HBox.setHgrow(gap, Priority.ALWAYS);
                                HBox top = new HBox(8, number, gap, badge);
                                top.setAlignment(Pos.CENTER_LEFT);

                                String restName =
                                        order.getRestaurant() != null
                                                ? order.getRestaurant().getName()
                                                : "Restaurant";
                                Label restaurant = new Label(restName);
                                restaurant.setWrapText(true);
                                restaurant.setMinWidth(0);
                                restaurant.setMaxWidth(Double.MAX_VALUE);
                                restaurant.getStyleClass().add("order-card-restaurant");

                                String custName =
                                        order.getCustomer() != null
                                                ? order.getCustomer().getUsername()
                                                : "Customer";
                                Label meta =
                                        new Label(
                                                custName
                                                        + " · "
                                                        + (order.getDriver() == null
                                                                ? "No driver"
                                                                : order.getDriver()
                                                                        .getDriverName()));
                                meta.getStyleClass().add("order-card-meta");

                                Label total = new Label(money(order.getFinalPrice()));
                                total.getStyleClass().add("order-card-price");
                                Region spacer = new Region();
                                HBox.setHgrow(spacer, Priority.ALWAYS);
                                HBox bottom = new HBox(8, meta, spacer, total);
                                bottom.setAlignment(Pos.CENTER_LEFT);

                                VBox card = new VBox(10, top, restaurant, bottom);
                                card.getStyleClass().add("order-card");
                                card.prefWidthProperty().bind(widthProperty().subtract(12));
                                card.setMinWidth(0);
                                setGraphic(card);
                            }
                        });
        ordersList
                .getSelectionModel()
                .selectedItemProperty()
                .addListener((o, a, b) -> showDetails(b));
    }

    @Override
    protected void onSessionReady() {
        showDetails(null);
        handleRefresh();
    }

    @Override
    public void selectOrder(int orderId) {
        this.preferredOrderId = orderId;
        if (!loading) applyFilters();
    }

    @FXML
    public void handleRefresh() {
        if (loading || isMutating()) return;
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected != null && preferredOrderId == null) {
            preferredOrderId = selected.getOrderID();
        }
        loading = true;
        feedbackLabel.setText("");
        read(
                () -> session.services().listAllOrders(session.user()),
                result -> {
                    loading = false;
                    orders = List.copyOf(result);
                    updateStats();
                    applyFilters();
                    feedbackLabel.setText(
                            orders.isEmpty() ? "No orders in the system yet." : "");
                },
                error -> {
                    loading = false;
                    feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.LOAD));
                });
    }

    private void updateStats() {
        totalOrdersValue.setText(Integer.toString(orders.size()));
        pendingOrdersValue.setText(
                Long.toString(
                        orders.stream()
                                .filter(o -> o.getOrderStatus() == OrderStatus.PENDING)
                                .count()));
        activeOrdersValue.setText(
                Long.toString(
                        orders.stream()
                                .filter(o -> MyOrdersController.active(o.getOrderStatus()))
                                .count()));
        deliveredOrdersValue.setText(
                Long.toString(
                        orders.stream()
                                .filter(o -> o.getOrderStatus() == OrderStatus.DELIVERED)
                                .count()));
    }

    private void applyFilters() {
        String statusSelection = statusFilter.getValue();
        String query =
                searchOrderField.getText() == null
                        ? ""
                        : searchOrderField.getText().trim().toLowerCase(Locale.ROOT);

        List<Order> visible =
                orders.stream()
                        .filter(
                                o ->
                                        statusSelection == null
                                                || statusSelection.equals("All orders")
                                                || statusLabel(o.getOrderStatus())
                                                        .equalsIgnoreCase(statusSelection))
                        .filter(
                                o -> {
                                    if (query.isEmpty()) return true;
                                    String idStr = "#" + o.getOrderID();
                                    String rest =
                                            o.getRestaurant() != null
                                                            && o.getRestaurant().getName() != null
                                                    ? o.getRestaurant()
                                                            .getName()
                                                            .toLowerCase(Locale.ROOT)
                                                    : "";
                                    String cust =
                                            o.getCustomer() != null
                                                            && o.getCustomer().getUsername() != null
                                                    ? o.getCustomer()
                                                            .getUsername()
                                                            .toLowerCase(Locale.ROOT)
                                                    : "";
                                    return idStr.contains(query)
                                            || rest.contains(query)
                                            || cust.contains(query);
                                })
                        .toList();

        Integer targetId = preferredOrderId;
        if (targetId == null && ordersList.getSelectionModel().getSelectedItem() != null) {
            targetId = ordersList.getSelectionModel().getSelectedItem().getOrderID();
        }
        ordersList.getItems().setAll(visible);
        Order match = null;
        for (Order o : visible) {
            if (Objects.equals(targetId, o.getOrderID())) {
                match = o;
                break;
            }
        }
        if (match != null) {
            ordersList.getSelectionModel().select(match);
        } else if (!visible.isEmpty()) {
            ordersList.getSelectionModel().selectFirst();
        } else {
            showDetails(null);
        }
        if (!loading) preferredOrderId = null;
    }

    private void showDetails(Order order) {
        boolean hasOrder = order != null;
        orderDetail.setVisible(hasOrder);
        orderDetail.setManaged(hasOrder);
        emptyDetailLabel.setVisible(!hasOrder);
        emptyDetailLabel.setManaged(!hasOrder);
        if (!hasOrder) {
            cancelOrderButton.setDisable(true);
            advanceStatusButton.setDisable(true);
            paymentAmountField.setDisable(true);
            recordPaymentButton.setDisable(true);
            return;
        }

        OrderStatus st = order.getOrderStatus();
        boolean awaitingDriver = st == OrderStatus.READY && order.getDriver() == null;
        boolean awaitingPayment = st == OrderStatus.OUT_FOR_DELIVERY && !order.isPaid();

        detailTitle.setText("Order #" + order.getOrderID());
        detailStatus.setText(statusLabel(order.getOrderStatus()));
        styleStatusBadge(detailStatus, order.getOrderStatus());
        detailType.setText(
                order instanceof ScheduledOrder s
                        ? "Scheduled Order · "
                                + s.getScheduledDeliveryTime()
                                        .format(
                                                DateTimeFormatter.ofPattern(
                                                        "dd MMM yyyy, HH:mm", Locale.ENGLISH))
                        : order instanceof ExpressOrder
                                ? "Express Order (+$5.00 fee)"
                                : "Standard Order");

        detailRestaurant.setText(
                order.getRestaurant() != null ? order.getRestaurant().getName() : "Unknown");
        String custInfo =
                order.getCustomer() != null
                        ? "Customer: "
                                + (order.getCustomer().getFullName() != null
                                                && !order.getCustomer().getFullName().isBlank()
                                        ? order.getCustomer().getFullName()
                                                + " ("
                                                + order.getCustomer().getUsername()
                                                + ")"
                                        : order.getCustomer().getUsername())
                        : "Customer: N/A";
        detailCustomer.setText(custInfo);

        orderItems.getChildren().clear();
        for (OrderItem item : order.getOrderItemList()) {
            Label qty = new Label(Integer.toString(item.getQuantity()));
            qty.getStyleClass().add("quantity-tag");
            Label name = new Label(item.getMenuItem().getName());
            name.getStyleClass().add("receipt-item-name");
            name.setWrapText(true);
            HBox.setHgrow(name, Priority.ALWAYS);
            Label price = new Label(money(item.getMenuItem().getPrice() * item.getQuantity()));
            price.getStyleClass().add("receipt-item-price");
            HBox row = new HBox(10, qty, name, price);
            row.setAlignment(Pos.CENTER_LEFT);
            orderItems.getChildren().add(row);
        }

        subtotalValue.setText(money(order.getTotalPrice()));
        deliveryValue.setText(money(order.getDeliveryCharge()));
        double adjustment = order.getPriceAdjustment();
        boolean hasAdjustment = Math.abs(adjustment) > 0.005;
        if (adjustmentRow != null) {
            adjustmentRow.setVisible(hasAdjustment);
            adjustmentRow.setManaged(hasAdjustment);
        }
        if (hasAdjustment && adjustmentLabel != null && adjustmentValue != null) {
            adjustmentLabel.setText(
                    adjustment < 0 ? "Promotional discount" : "Peak-hour adjustment");
            adjustmentValue.setText(
                    (adjustment < 0 ? "- " : "+ ") + money(Math.abs(adjustment)));
        }
        totalValue.setText(money(order.getFinalPrice()));
        detailAddress.setText(order.getDeliveryAddress());
        detailDistance.setText(
                String.format(Locale.US, "Distance: %.1f km", order.getDeliveryDistance()));
        detailDriver.setText(
                order.getDriver() == null
                        ? (awaitingDriver ? "Unassigned · Assign a driver before dispatching the order." : "Unassigned")
                        : order.getDriver().getDriverName()
                                + " (ID #"
                                + order.getDriver().getDriverID()
                                + ")");
        detailPayment.setText(
                order.isPaid()
                        ? "PAID · Cash payment recorded (" + money(order.getFinalPrice()) + ")"
                        : "UNPAID · Cash on delivery due: " + money(order.getFinalPrice())
                                + (awaitingPayment ? ". Record cash payment before marking the order as Delivered." : ""));

        paymentAmountField.setText(String.format(Locale.US, "%.2f", order.getFinalPrice()));

        boolean terminal = st == OrderStatus.DELIVERED || st == OrderStatus.CANCELLED;

        boolean canReprice = st == OrderStatus.PENDING && !order.isPaid();
        pricingStrategyCombo.setDisable(!canReprice);
        applyPricingButton.setDisable(!canReprice);

        boolean canAssignDriver =
                !terminal && st != OrderStatus.OUT_FOR_DELIVERY && order.getDriver() == null;
        driverStrategyCombo.setDisable(!canAssignDriver);
        assignDriverButton.setDisable(!canAssignDriver);

        boolean canPay = st == OrderStatus.OUT_FOR_DELIVERY && !order.isPaid();
        paymentAmountField.setDisable(!canPay);
        recordPaymentButton.setDisable(!canPay);

        OrderStatus next = nextStatus(st);
        if (next == null) {
            advanceStatusButton.setText("Completed");
            advanceStatusButton.setDisable(true);
        } else {
            advanceStatusButton.setText("Advance to " + statusLabel(next));
            advanceStatusButton.setDisable(awaitingDriver || awaitingPayment);
        }

        boolean canCancel = st == OrderStatus.PENDING && !order.isPaid();
        cancelOrderButton.setDisable(!canCancel);
    }

    private static OrderStatus nextStatus(OrderStatus current) {
        if (current == null) return null;
        return switch (current) {
            case PENDING -> OrderStatus.CONFIRMED;
            case CONFIRMED -> OrderStatus.PREPARING;
            case PREPARING -> OrderStatus.READY;
            case READY -> OrderStatus.OUT_FOR_DELIVERY;
            case OUT_FOR_DELIVERY -> OrderStatus.DELIVERED;
            default -> null;
        };
    }

    private PricingStrategy resolvePricingStrategy() {
        String val = pricingStrategyCombo.getValue();
        if (val == null) return new NormalPricingStrategy();
        if (val.startsWith("Peak-Hour")) return new PeakHourPricingStrategy();
        if (val.startsWith("Promotional")) return new PromotionalPricingStrategy();
        if (val.startsWith("Express")) return new ExpressPricingStrategy();
        return new NormalPricingStrategy();
    }

    private DriverSelectionStrategy resolveDriverStrategy() {
        String val = driverStrategyCombo.getValue();
        if ("Fastest Driver".equals(val)) return new FastestDriverStrategy();
        return new NearestDriverStrategy();
    }

    private void replaceOrder(Order updated, String successMsg) {
        orders =
                orders.stream()
                        .map(o -> o.getOrderID() == updated.getOrderID() ? updated : o)
                        .toList();
        preferredOrderId = updated.getOrderID();
        updateStats();
        applyFilters();
        feedbackLabel.setText(successMsg);
    }

    @FXML
    public void handleApplyPricing() {
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected == null || isMutating()) return;
        PricingStrategy strategy = resolvePricingStrategy();
        int id = selected.getOrderID();
        double dist = selected.getDeliveryDistance();
        mutate(
                applyPricingButton,
                () -> session.services().applyDynamicPricing(session.user(), id, dist, strategy),
                updated ->
                        replaceOrder(
                                updated,
                                "Applied "
                                        + pricingStrategyCombo.getValue()
                                        + " to Order #"
                                        + id
                                        + " (New total: "
                                        + money(updated.getFinalPrice())
                                        + ")."),
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }

    @FXML
    public void handleAssignDriver() {
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected == null || isMutating()) return;
        DriverSelectionStrategy strategy = resolveDriverStrategy();
        int id = selected.getOrderID();
        mutate(
                assignDriverButton,
                () -> session.services().assignDriver(session.user(), id, strategy),
                updated ->
                        replaceOrder(
                                updated,
                                "Assigned driver "
                                        + updated.getDriver().getDriverName()
                                        + " to Order #"
                                        + id
                                        + " using "
                                        + driverStrategyCombo.getValue()
                                        + "."),
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }

    @FXML
    public void handleRecordPayment() {
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected == null || isMutating()) return;
        double amount;
        try {
            amount = Double.parseDouble(paymentAmountField.getText().trim());
        } catch (NumberFormatException e) {
            feedbackLabel.setText("Enter a valid numeric cash payment amount.");
            return;
        }
        int id = selected.getOrderID();
        mutate(
                recordPaymentButton,
                () -> session.services().recordCashPayment(session.user(), id, amount),
                updated ->
                        replaceOrder(
                                updated,
                                "Cash payment of "
                                        + money(amount)
                                        + " recorded for Order #"
                                        + id
                                        + "."),
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }

    @FXML
    public void handleAdvanceStatus() {
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected == null || isMutating()) return;
        OrderStatus next = nextStatus(selected.getOrderStatus());
        if (next == null) return;
        int id = selected.getOrderID();
        mutate(
                advanceStatusButton,
                () -> session.services().advanceOrderStatus(session.user(), id, next),
                updated ->
                        replaceOrder(
                                updated,
                                "Order #"
                                        + id
                                        + " status updated to "
                                        + statusLabel(updated.getOrderStatus())
                                        + "."),
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }

    @FXML
    public void handleCancelOrder() {
        Order selected = ordersList.getSelectionModel().getSelectedItem();
        if (selected == null || isMutating()) return;
        int id = selected.getOrderID();
        mutate(
                cancelOrderButton,
                () -> session.services().cancelOrder(session.user(), id),
                updated -> replaceOrder(updated, "Order #" + id + " has been cancelled."),
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }
}
