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
import org.example.fooddelivery.service.CustomerServices;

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

    private boolean quoteAvailable;
    private String quoteFeedback;
    private String feedbackBeforeQuote;

    private void invalidatePendingSubmission() {
        if (session != null && !session.isClosed()) {
            session.cart().invalidateCheckoutSubmission();
        }
    }

    @Override
    protected void onSessionReady() {
        if (orderTypeCombo != null) {
            orderTypeCombo.getItems().setAll("Standard", "Express", "Scheduled");
            orderTypeCombo.setValue("Standard");
            orderTypeCombo.valueProperty().addListener((o, a, b) -> {
                invalidatePendingSubmission();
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
        if (scheduledTimeField != null) {
            scheduledTimeField.textProperty().addListener((o, a, b) -> {
                invalidatePendingSubmission();
                updateButton();
            });
        }
        addressField.setText(session.user().getAddress());
        addressField.textProperty().addListener((o, a, b) -> {
            invalidatePendingSubmission();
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
        clearCartButton.setDisable(cart.isEmpty());
        session.cartChanged();
        updateButton();
    }

    private void updateQuoteSummary() {
        ShoppingCart cart = session.cart();
        subtotalValue.setText(money(cart.subtotal()));
        String currentAddress = addressField != null ? addressField.getText() : session.user().getAddress();
        try {
            var quote = session.services().quote(cart, session.user(), selectedOrderType(), currentAddress);
            deliveryValue.setText(money(quote.deliveryFee()));
            totalValue.setText(money(quote.total()));
            quoteAvailable = true;
            showQuoteError(null);
        } catch (CustomerServices.QuoteUnavailableException ex) {
            quoteAvailable = false;
            deliveryValue.setText("—");
            totalValue.setText("—");
            showQuoteError(UserErrorMessages.message(ex, UserErrorMessages.Operation.QUOTE));
        }
    }

    private void showQuoteError(String error) {
        String feedback = feedbackLabel.getText();
        if (quoteFeedback != null && quoteFeedback.equals(feedback)) feedback = feedbackBeforeQuote;
        quoteFeedback = null;
        feedbackBeforeQuote = null;
        if (error != null) {
            feedbackBeforeQuote = feedback == null ? "" : feedback;
            quoteFeedback = feedbackBeforeQuote.isBlank() ? error : feedbackBeforeQuote + " " + error;
            feedback = quoteFeedback;
        }
        feedbackLabel.setText(feedback);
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
            invalidatePendingSubmission();
            render();
        } catch (RuntimeException ex) {
            feedbackLabel.setText(UserErrorMessages.message(ex, UserErrorMessages.Operation.CART));
        }
    }

    private void updateButton() {
        updateQuoteSummary();
        placeOrderButton.setDisable(
                isMutating()
                        || !quoteAvailable
                        || !hasValidScheduledTime()
                        || session.cart().isEmpty()
                        || session.cart().subtotal() < 10
                        || addressField.getText() == null
                        || addressField.getText().isBlank());
    }

    private boolean hasValidScheduledTime() {
        if (!"Scheduled".equalsIgnoreCase(selectedOrderType())) return true;
        try {
            return scheduledTimeField != null && scheduledTimeField.getText() != null
                    && LocalDateTime.parse(scheduledTimeField.getText().trim(), SCHEDULE_FORMAT).isAfter(LocalDateTime.now());
        } catch (DateTimeParseException ex) {
            return false;
        }
    }

    @FXML
    private void handleClearCart() {
        change(() -> session.cart().clear());
    }

    @FXML
    private void handlePlaceOrder() {
        if (isMutating()) return;
        updateButton();
        if (!quoteAvailable || session.cart().isEmpty() || session.cart().subtotal() < 10) return;
        String address = addressField.getText().trim();
        String type = selectedOrderType();
        final LocalDateTime scheduledTime;
        if ("Scheduled".equalsIgnoreCase(type)) {
            String rawTime = scheduledTimeField == null || scheduledTimeField.getText() == null
                    ? ""
                    : scheduledTimeField.getText().trim();
            try {
                scheduledTime = LocalDateTime.parse(rawTime, SCHEDULE_FORMAT);
                if (!scheduledTime.isAfter(LocalDateTime.now())) {
                    feedbackLabel.setText("Scheduled delivery time must be in the future.");
                    return;
                }
            } catch (DateTimeParseException ex) {
                feedbackLabel.setText("Enter scheduled time as yyyy-MM-dd HH:mm (e.g. "
                        + LocalDateTime.now().plusHours(1).format(SCHEDULE_FORMAT) + ").");
                return;
            }
        } else {
            scheduledTime = null;
        }
        ShoppingCart.Snapshot snapshot =
                session.cart().checkoutSnapshot(address, type, scheduledTime);
        feedbackLabel.setText("");
        mutate(
                placeOrderButton,
                () -> session.services().checkout(
                        session.user(),
                        snapshot,
                        address,
                        type,
                        scheduledTime,
                        snapshot.submissionId()),
                order -> {
                    String warning = session.services().consumeLastCheckoutWarning();
                    invalidatePendingSubmission();
                    session.cart().clear();
                    session.cartChanged();
                    render();
                    feedbackLabel.setText(warning != null
                            ? warning
                            : "Order #" + order.getOrderID() + " placed successfully.");
                    try {
                        MyOrdersController page =
                                (MyOrdersController)
                                        CustomerNavigation.open(
                                                placeOrderButton, "MyOrders.fxml", session);
                        if (page != null) {
                            page.showPlacedOrder(order.getOrderID(), warning);
                        }
                    } catch (IOException e) {
                        feedbackLabel.setText(
                                warning != null
                                        ? warning
                                        : "Order #"
                                                + order.getOrderID()
                                                + " was saved. Open My Orders to view it.");
                    }
                },
                error -> {
                    feedbackLabel.setText(UserErrorMessages.message(error, UserErrorMessages.Operation.CHECKOUT));
                    updateButton();
                });
    }
}
