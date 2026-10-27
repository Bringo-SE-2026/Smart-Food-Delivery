package org.example.fooddelivery.presentation;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.example.fooddelivery.service.ShoppingCart;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

public class CartController extends CustomerPageController {
    private static final DateTimeFormatter SCHEDULE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @FXML private VBox cartItems, emptyCartBox;
    @FXML
    private Label restaurantLabel,
            itemCountLabel,
            subtotalValue,
            deliveryValue,
            totalValue,
            feedbackLabel;
    @FXML private ComboBox<String> orderTypeCombo;
    @FXML private TextField scheduledTimeField;
    @FXML private TextField addressField;
    @FXML private Button placeOrderButton, clearCartButton;

    @Override
    protected void onSessionReady() {
        if (orderTypeCombo != null) {
            orderTypeCombo.getItems().setAll("Standard", "Express", "Scheduled");
            orderTypeCombo.setValue("Standard");
            orderTypeCombo.valueProperty().addListener((o, a, b) -> {
                boolean sched = "Scheduled".equalsIgnoreCase(b);
                if (scheduledTimeField != null) {
                    scheduledTimeField.setVisible(sched);
                    scheduledTimeField.setManaged(sched);
                    if (sched && (scheduledTimeField.getText() == null || scheduledTimeField.getText().isBlank())) {
                        scheduledTimeField.setText(LocalDateTime.now().plusHours(1).format(SCHEDULE_FORMAT));
                    }
                }
                render();
            });
        }
        addressField.setText(session.user().getAddress());
        addressField.textProperty().addListener((o, a, b) -> {
            if (!session.cart().isEmpty()) {
                var quote = session.services().quote(session.cart(), session.user(), selectedOrderType(), addressField.getText());
                subtotalValue.setText(money(quote.subtotal()));
                deliveryValue.setText(money(quote.deliveryFee()));
                totalValue.setText(money(quote.total()));
            }
            updateButton();
        });
        render();
    }

    private String selectedOrderType() {
        return orderTypeCombo == null || orderTypeCombo.getValue() == null
                ? "Standard"
                : orderTypeCombo.getValue();
    }

    private void render() {
        ShoppingCart cart = session.cart();
        cartItems.getChildren().clear();
        for (ShoppingCart.Line line : cart.lines()) cartItems.getChildren().add(row(line));
        emptyCartBox.setVisible(cart.isEmpty());
        emptyCartBox.setManaged(cart.isEmpty());
        restaurantLabel.setText(
                cart.isEmpty() ? "Ready when you are" : cart.restaurant().getName());
        itemCountLabel.setText(
                cart.totalQuantity() + (cart.totalQuantity() == 1 ? " item" : " items"));
        var quote = session.services().quote(cart, session.user(), selectedOrderType(), addressField == null ? null : addressField.getText());
        subtotalValue.setText(money(quote.subtotal()));
        deliveryValue.setText(money(quote.deliveryFee()));
        totalValue.setText(money(quote.total()));
        clearCartButton.setDisable(cart.isEmpty());
        session.cartChanged();
        updateButton();
    }

    private HBox row(ShoppingCart.Line line) {
        Label name = new Label(line.name());
        name.setWrapText(true);
        name.setMaxWidth(Double.MAX_VALUE);
        name.setMinWidth(0);
        name.setId("cart-item-name-" + line.itemId());
        name.getStyleClass().add("cart-item-title");
        Label price = new Label(money(line.unitPrice()) + " each");
        price.getStyleClass().add("muted");
        Button minus = new Button("−");
        minus.setId("decrease-" + line.itemId());
        minus.getStyleClass().add("quantity-button");
        minus.setAccessibleText("Decrease quantity of " + line.name());
        Button plus = new Button("+");
        plus.setId("increase-" + line.itemId());
        plus.getStyleClass().add("quantity-button");
        plus.setAccessibleText("Increase quantity of " + line.name());
        Label count = new Label(Integer.toString(line.quantity()));
        count.setMinWidth(Region.USE_PREF_SIZE);
        count.getStyleClass().add("quantity-value");
        minus.setOnAction(
                e ->
                        change(
                                () -> {
                                    if (line.quantity() == 1) session.cart().remove(line.itemId());
                                    else
                                        session.cart()
                                                .setQuantity(line.itemId(), line.quantity() - 1);
                                }));
        plus.setOnAction(
                e ->
                        change(
                                () ->
                                        session.cart()
                                                .setQuantity(
                                                        line.itemId(),
                                                        Math.addExact(line.quantity(), 1))));
        HBox quantity = new HBox(2, minus, count, plus);
        quantity.setAlignment(Pos.CENTER);
        quantity.getStyleClass().add("quantity-control");
        Button remove = new Button("Remove", new UiIcon("trash", 14));
        remove.setId("remove-" + line.itemId());
        remove.getStyleClass().add("remove-button");
        remove.setAccessibleText("Remove " + line.name());
        remove.setOnAction(e -> change(() -> session.cart().remove(line.itemId())));
        Label total = new Label(money(line.total()));
        total.setMinWidth(Region.USE_PREF_SIZE);
        total.getStyleClass().add("cart-item-total");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox controls = new HBox(12, quantity, space, total);
        controls.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(10, name, price, controls, remove);
        content.setMinWidth(0);
        content.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(content, Priority.ALWAYS);
        HBox row = new HBox(content);
        row.getStyleClass().add("cart-row");
        return row;
    }

    private void change(Runnable action) {
        try {
            action.run();
            feedbackLabel.setText("");
            render();
        } catch (RuntimeException ex) {
            feedbackLabel.setText(errorMessage(ex));
        }
    }

    private void updateButton() {
        placeOrderButton.setDisable(
                isMutating()
                        || session.cart().isEmpty()
                        || session.cart().subtotal() < 10
                        || !org.example.fooddelivery.service.OrderService.isValidDeliveryAddress(addressField.getText()));
    }

    @FXML
    private void handleClearCart() {
        change(() -> session.cart().clear());
    }

    @FXML
    private void handlePlaceOrder() {
        if (isMutating() || placeOrderButton.isDisabled()) return;
        var snapshot = session.cart().snapshot();
        String address = addressField.getText().trim();
        String type = selectedOrderType();
        final LocalDateTime scheduledTime;
        if ("Scheduled".equalsIgnoreCase(type)) {
            String rawTime = scheduledTimeField == null || scheduledTimeField.getText() == null
                    ? ""
                    : scheduledTimeField.getText().trim();
            try {
                scheduledTime = LocalDateTime.parse(rawTime, SCHEDULE_FORMAT);
            } catch (DateTimeParseException ex) {
                feedbackLabel.setText("Enter scheduled time as yyyy-MM-dd HH:mm (e.g. "
                        + LocalDateTime.now().plusHours(1).format(SCHEDULE_FORMAT) + ").");
                return;
            }
        } else {
            scheduledTime = null;
        }
        feedbackLabel.setText("");
        mutate(
                placeOrderButton,
                () -> session.services().checkout(session.user(), snapshot, address, type, scheduledTime),
                order -> {
                    session.cart().clear();
                    session.cartChanged();
                    render();
                    feedbackLabel.setText("Order #" + order.getOrderID() + " placed successfully.");
                    try {
                        MyOrdersController page =
                                (MyOrdersController)
                                        CustomerNavigation.open(
                                                placeOrderButton, "MyOrders.fxml", session);
                        if (page != null) {
                            page.showPlacedOrder(order.getOrderID());
                        }
                    } catch (IOException e) {
                        feedbackLabel.setText(
                                "Order #"
                                        + order.getOrderID()
                                        + " was saved. Open My Orders to view it.");
                    }
                },
                error -> {
                    feedbackLabel.setText(errorMessage(error));
                    updateButton();
                });
    }
}
