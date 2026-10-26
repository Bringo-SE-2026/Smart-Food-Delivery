package org.example.fooddelivery.presentation;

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
    private final Button logout = new Button("Logout", new UiIcon("logout", 19));

    public CustomerSidebar() {
        getStyleClass().add("sidebar");
        setPrefWidth(155);
        setMinWidth(155);
        setMaxWidth(155);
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
        Button cart = add("Cart.fxml", "navCart", "Cart", "cart");
        cartCount.setId("cartCount");
        cartCount.getStyleClass().add("cart-count");
        cartCount.setMouseTransparent(true);
        cartCount.setMaxSize(25, 23);
        cartCount.setAlignment(Pos.CENTER);
        int cartIndex = getChildren().indexOf(cart);
        getChildren().remove(cart);
        StackPane cartRow = new StackPane(cart, cartCount);
        StackPane.setAlignment(cartCount, Pos.CENTER_RIGHT);
        StackPane.setMargin(cartCount, new Insets(0, 9, 0, 0));
        getChildren().add(cartIndex, cartRow);
        add("Profile.fxml", "navProfile", "Profile", "user");
        Region space = new Region();
        VBox.setVgrow(space, Priority.ALWAYS);
        logout.setId("logoutButton");
        logout.getStyleClass().add("nav-button");
        logout.setMaxWidth(Double.MAX_VALUE);
        getChildren().addAll(space, new Separator(), logout);
    }

    private Button add(String file, String id, String title, String icon) {
        Button b = new Button(title, new UiIcon(icon, 19));
        b.setId(id);
        b.getStyleClass().add("nav-button");
        b.setMaxWidth(Double.MAX_VALUE);
        buttons.put(file, b);
        getChildren().add(b);
        return b;
    }

    public void bind(
            CustomerSession session, BiConsumer<Node, String> navigate, Consumer<Node> signOut) {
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
        cartCount.textProperty().unbind();
        cartCount.visibleProperty().unbind();
    }
}
