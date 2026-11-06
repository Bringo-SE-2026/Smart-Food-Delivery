package org.example.fooddelivery.presentation;

import javafx.fxml.FXML;
import javafx.geometry.NodeOrientation;
import java.text.Bidi;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.stage.Stage;
import org.example.fooddelivery.domain.Order;
import java.util.Locale;
import java.util.Objects;
import javafx.scene.layout.HBox;

public class OrderSuccessController {
    @FXML private Label orderIdValue;
    @FXML private Label restaurantValue;
    @FXML private Label statusValue;
    @FXML private Label subtotalValue;
    @FXML private Label deliveryFeeValue;
    @FXML private HBox adjustmentRow;
    @FXML private Label adjustmentCaption;
    @FXML private Label adjustmentValue;
    @FXML private Label finalTotalValue;
    @FXML private Label addressValue;
    @FXML private Button doneButton;
    @FXML private Label warningLabel;

    public void setOrder(Order order) {
        setOrder(order, null);
    }

    public void setOrder(Order order, String warning) {
        Objects.requireNonNull(order, "A created order is required.");
        orderIdValue.setText("#" + order.getOrderID());
        restaurantValue.setText(order.getRestaurant() == null
                ? "Not available" : text(order.getRestaurant().getName()));
        statusValue.setText(order.getOrderStatus() == null
                ? "Not available" : order.getOrderStatus().name().replace('_', ' '));
        subtotalValue.setText(money(order.getTotalPrice()));
        deliveryFeeValue.setText(money(order.getDeliveryCharge()));
        double adjustment = order.getPriceAdjustment();
        boolean hasAdjustment = Math.abs(adjustment) > 0.005;
        if (adjustmentRow != null) {
            adjustmentRow.setVisible(hasAdjustment);
            adjustmentRow.setManaged(hasAdjustment);
        }
        if (hasAdjustment && adjustmentCaption != null && adjustmentValue != null) {
            adjustmentCaption.setText(adjustment < 0 ? "Promotional discount" : "Peak-hour adjustment");
            adjustmentValue.setText((adjustment < 0 ? "- " : "+ ") + money(Math.abs(adjustment)));
        }
        finalTotalValue.setText(money(order.getFinalPrice()));
        String address = text(order.getDeliveryAddress());
        addressValue.setText(address);
        Tooltip tooltip = new Tooltip(address);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(500);
        addressValue.setTooltip(tooltip);
        addressValue.setNodeOrientation(new Bidi(address, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()
                ? NodeOrientation.LEFT_TO_RIGHT : NodeOrientation.RIGHT_TO_LEFT);
        boolean hasWarning = warning != null && !warning.isBlank();
        if (warningLabel != null) {
            warningLabel.setText(hasWarning ? warning.trim() : "");
            warningLabel.setVisible(hasWarning);
            warningLabel.setManaged(hasWarning);
        }
    }
    public String getWarningText() {
        return warningLabel != null ? warningLabel.getText() : "";
    }
    private static String text(String text) {
        return text == null || text.isBlank() ? "Not provided" : text.trim();
    }
    private static String money(double amount) { return String.format(Locale.US, "$%.2f", amount); }
    @FXML private void handleDone() { ((Stage) doneButton.getScene().getWindow()).close(); }
}
