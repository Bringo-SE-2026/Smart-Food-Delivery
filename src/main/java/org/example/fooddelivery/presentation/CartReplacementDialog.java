package org.example.fooddelivery.presentation;

import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Window;

final class CartReplacementDialog {
    private CartReplacementDialog() {
    }

    static boolean confirm(Window owner) {
        Dialog<Boolean> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Replace your cart?");

        Label title = new Label("Replace your cart?");
        title.getStyleClass().add("section-heading");
        Label message = new Label("Your cart contains items from another restaurant. "
                + "Replacing it will remove the current items.");
        message.setWrapText(true);
        message.setMaxWidth(380);
        message.getStyleClass().add("body-text");
        VBox content = new VBox(12, title, message);

        ButtonType replace = new ButtonType("Replace Cart", ButtonData.OK_DONE);
        ButtonType keep = new ButtonType("Keep Current Cart", ButtonData.CANCEL_CLOSE);
        DialogPane pane = dialog.getDialogPane();
        pane.getStylesheets().add(CartReplacementDialog.class
                .getResource("/org/example/fooddelivery/customer-theme.css").toExternalForm());
        pane.getStyleClass().addAll("app-root", "cart-replacement-dialog");
        pane.setContent(content);
        pane.getButtonTypes().setAll(keep, replace);
        Button replaceButton = (Button) pane.lookupButton(replace);
        replaceButton.getStyleClass().add("primary-button");
        replaceButton.setDefaultButton(false);
        Button keepButton = (Button) pane.lookupButton(keep);
        keepButton.getStyleClass().add("secondary-button");
        keepButton.setDefaultButton(true);
        keepButton.setCancelButton(true);
        dialog.setResultConverter(button -> button == replace);
        dialog.setOnShown(event -> {
            dialog.setX(owner.getX() + (owner.getWidth() - dialog.getWidth()) / 2);
            dialog.setY(owner.getY() + (owner.getHeight() - dialog.getHeight()) / 2);
            keepButton.requestFocus();
        });
        return dialog.showAndWait().orElse(false);
    }
}