package org.example.fooddelivery.presentation;

import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class CustomerSidebar extends VBox {
    private final Map<String, Button> buttons = new LinkedHashMap<>();
    private final Label cartCount = new Label();
    private final Label unread = new Label();
    private final Button logout = new Button("Logout", iconGraphic("logout"));

    public CustomerSidebar() {
        getStyleClass().addAll("sidebar", "customer-sidebar");
        setPrefWidth(182);
        setMinWidth(182);
        setMaxWidth(182);
        setSpacing(8);
        ImageView logo =
                new ImageView(new Image(getClass().getResourceAsStream("/bringo_logo.png")));
        logo.setViewport(new Rectangle2D(305, 37, 820, 745));
        logo.setFitWidth(55);
        logo.setFitHeight(50);
        logo.setPreserveRatio(true);
        Label brand = new Label("BRINGO");
        brand.getStyleClass().add("brand");
        VBox identity = new VBox(4, logo, brand);
        identity.setAlignment(Pos.CENTER);
        identity.getStyleClass().add("brand-block");
        getChildren().add(identity);
        add("BringoHome.fxml", "navHome", "Home", "home");
        add("Restaurants.fxml", "navRestaurants", "Restaurants", "restaurant");
        add("MyOrders.fxml", "navMyOrders", "My Orders", "orders");
        Button notifications = add("Notifications.fxml", "navNotifications", "Notifications", "bell");
        notifications.getStyleClass().add("notification-nav");
        unread.setId("sidebarNotificationCount");
        unread.getStyleClass().add("notification-count");
        unread.setVisible(false);
        addBadge(notifications, unread);
        Button cart = add("Cart.fxml", "navCart", "Cart", "cart");
        cartCount.setId("cartCount");
        cartCount.getStyleClass().add("cart-count");
        cartCount.setVisible(false);
        addBadge(cart, cartCount);
        add("Profile.fxml", "navProfile", "Profile", "user");
        Region space = new Region();
        VBox.setVgrow(space, Priority.ALWAYS);
        logout.setId("logoutButton");
        logout.getStyleClass().add("nav-button");
        logout.setMaxWidth(Double.MAX_VALUE);
        getChildren().addAll(space, new Separator(), logout);
    }

    private Button add(String file, String id, String title, String icon) {
        Button b = new Button(title, iconGraphic(icon));
        b.setId(id);
        b.getStyleClass().add("nav-button");
        b.setMaxWidth(Double.MAX_VALUE);
        buttons.put(file, b);
        getChildren().add(b);
        return b;
    }

    private static StackPane iconGraphic(String name) {
        StackPane graphic = new StackPane(new UiIcon(name, 19));
        graphic.getStyleClass().add("customer-nav-icon");
        graphic.setMouseTransparent(true);
        return graphic;
    }

    private void addBadge(Button button, Label badge) {
        badge.getStyleClass().add("customer-nav-badge");
        badge.setMouseTransparent(true);
        StackPane overlay = new StackPane(badge);
        overlay.setMinSize(0, 0);
        overlay.setPrefSize(0, 0);
        overlay.setMouseTransparent(true);
        StackPane.setAlignment(badge, Pos.CENTER_RIGHT);
        StackPane.setMargin(badge, new Insets(0, 8, 0, 0));
        int index = getChildren().indexOf(button);
        getChildren().remove(index);
        StackPane row = new StackPane(button, overlay);
        row.getStyleClass().add("customer-nav-row");
        getChildren().add(index, row);
    }

    public void bind(
            CustomerSession session, BiConsumer<Node, String> navigate, Consumer<Node> signOut) {
        unread.textProperty().bind(Bindings.createStringBinding(() ->
                session.unreadCountProperty().get() > 99 ? "99+" :
                        Integer.toString(session.unreadCountProperty().get()), session.unreadCountProperty()));
        unread.visibleProperty().bind(session.unreadCountProperty().greaterThan(0));
        cartCount.textProperty().bind(session.cartCountProperty().asString());
        cartCount.visibleProperty().bind(session.cartCountProperty().greaterThan(0));
        buttons.forEach((file, button) -> button.setOnAction(e -> navigate.accept(button, file)));
        logout.setOnAction(e -> signOut.accept(logout));
    }

    public void setActivePage(String file) {
        if (!buttons.containsKey(file))
            throw new IllegalArgumentException("Unknown customer page: " + file);
        buttons.forEach(
                (view, button) -> {
                    button.getStyleClass().removeAll("nav-active");
                    if (view.equals(file)) button.getStyleClass().add("nav-active");
                    button.setAccessibleHelp(view.equals(file) ? "Current page" : null);
                });
    }

    public void dispose() {
        unread.textProperty().unbind();
        unread.visibleProperty().unbind();
        cartCount.textProperty().unbind();
        cartCount.visibleProperty().unbind();
    }
}