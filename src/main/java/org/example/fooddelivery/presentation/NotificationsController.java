package org.example.fooddelivery.presentation;

import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.example.fooddelivery.domain.Notification;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

public final class NotificationsController extends CustomerPageController {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm")
            .withZone(ZoneId.systemDefault());
    @FXML private ListView<Notification> notificationList;
    @FXML private Label unreadSummary;
    @FXML private Label feedbackLabel;
    @FXML private Button markAllReadButton;

    @Override
    protected void onSessionReady() {
        notificationList.setItems(session.notifications());
        notificationList.setPlaceholder(new Label("You're all caught up. Order updates will appear here."));
        unreadSummary.textProperty().bind(session.unreadCountProperty().asString("%d unread"));
        feedbackLabel.textProperty().bind(session.notificationErrorProperty());
        markAllReadButton.disableProperty().bind(session.unreadCountProperty().isEqualTo(0));
        notificationList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(Notification notification, boolean empty) {
                super.updateItem(notification, empty);
                setText(null);
                setGraphic(null);
                if (empty || notification == null) return;
                Label heading = new Label("Order #" + notification.orderId());
                heading.getStyleClass().add("item-heading");
                Label message = new Label(notification.message());
                message.setWrapText(true);
                message.setMaxWidth(Double.MAX_VALUE);
                message.getStyleClass().add("body-text");
                Label time = new Label(TIME.format(notification.createdAt()));
                time.getStyleClass().add("muted");
                VBox text = new VBox(7, heading, message, time);
                text.setMinWidth(0);
                HBox.setHgrow(text, Priority.ALWAYS);
                Button read = new Button(notification.read() ? "Read" : "Mark read");
                read.setDisable(notification.read());
                read.setMinWidth(USE_PREF_SIZE);
                read.getStyleClass().add("text-button");
                read.setOnAction(e -> session.markNotificationsRead(List.of(notification.id())));
                HBox card = new HBox(14, new UiIcon("bell", 20), text, read);
                card.setAlignment(Pos.TOP_LEFT);
                card.getStyleClass().add("notification-card");
                if (!notification.read()) card.getStyleClass().add("notification-unread");
                card.prefWidthProperty().bind(notificationList.widthProperty().subtract(30));
                setGraphic(card);
            }
        });
    }

    @FXML
    private void handleMarkAllRead() {
        session.markNotificationsRead(session.notifications().stream()
                .filter(n -> !n.read()).map(Notification::id).toList());
    }

    @Override
    public void dispose() {
        notificationList.setItems(null);
        unreadSummary.textProperty().unbind();
        feedbackLabel.textProperty().unbind();
        markAllReadButton.disableProperty().unbind();
        super.dispose();
    }
}