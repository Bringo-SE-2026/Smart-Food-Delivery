package org.example.fooddelivery.presentation;

import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

public final class ManagerSidebar extends VBox {
    private final Map<String, Button> buttons = new LinkedHashMap<>();
    private final Button logout = new Button("Logout", new UiIcon("logout", 19));

    public ManagerSidebar() {
        getStyleClass().add("sidebar");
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
        add("manager_dashboard.fxml", "navManagerHome", "Dashboard", "home");
        add("ManagerOrders.fxml", "navManagerOrders", "Orders & Dispatch", "orders");
        add("ManagerRestaurants.fxml", "navManagerRestaurants", "Restaurants & Menu", "restaurant");
        add("ManagerDrivers.fxml", "navManagerDrivers", "Drivers Fleet", "truck");
        add("ManagerProfile.fxml", "navManagerProfile", "Profile", "user");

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
            ManagerSession session, BiConsumer<Node, String> navigate, Consumer<Node> signOut) {
        buttons.forEach((file, button) -> button.setOnAction(e -> navigate.accept(button, file)));
        logout.setOnAction(e -> signOut.accept(logout));
    }

    public void setActivePage(String file) {
        if (!buttons.containsKey(file))
            throw new IllegalArgumentException("Unknown manager page: " + file);
        buttons.forEach(
                (view, button) -> {
                    button.getStyleClass().removeAll("nav-active");
                    if (view.equals(file)) button.getStyleClass().add("nav-active");
                    button.setAccessibleHelp(view.equals(file) ? "Current page" : null);
                });
    }

    public void dispose() {
    }
}
