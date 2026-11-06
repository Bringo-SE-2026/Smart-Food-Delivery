package org.example.fooddelivery.presentation;

import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;

public final class NotificationBell extends StackPane {
    private final Button button = new Button("", new UiIcon("bell", 19));
    private final Label count = new Label();
    private final Tooltip tooltip = new Tooltip("Notifications");

    public NotificationBell() {
        setMinSize(42, 40);
        setPrefSize(42, 40);
        setMaxSize(42, 40);
        button.setId("notificationsButton");
        button.setMinSize(36, 36);
        button.setPrefSize(36, 36);
        button.getStyleClass().addAll("secondary-button", "notification-bell");
        button.setTooltip(tooltip);
        count.setId("notificationCount");
        count.getStyleClass().add("notification-count");
        count.setMouseTransparent(true);
        count.setVisible(false);
        count.setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
        StackPane.setAlignment(count, Pos.TOP_RIGHT);
        getChildren().addAll(button, count);
    }

    public void bind(CustomerSession session, Runnable open) {
        count.textProperty().bind(Bindings.createStringBinding(() ->
                session.unreadCountProperty().get() > 99 ? "99+" :
                        Integer.toString(session.unreadCountProperty().get()), session.unreadCountProperty()));
        count.visibleProperty().bind(session.unreadCountProperty().greaterThan(0));
        button.accessibleTextProperty().bind(Bindings.concat("Notifications, ", session.unreadCountProperty(), " unread"));
        tooltip.textProperty().bind(button.accessibleTextProperty());
        button.setOnAction(e -> open.run());
    }

    public void dispose() {
        count.textProperty().unbind();
        count.visibleProperty().unbind();
        button.accessibleTextProperty().unbind();
        tooltip.textProperty().unbind();
        button.setOnAction(null);
    }
}