package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.service.OrderService;
import org.example.fooddelivery.service.RestaurantService;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.example.fooddelivery.service.strategy.PricingStrategy;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MenuController {

    @FXML private Label lblRestaurantName;
    @FXML private Label lblCuisine;
    @FXML private Label lblMinOrder;
    @FXML private VBox menuItemsContainer;
    @FXML private ListView<String> cartListView;
    @FXML private Label lblSubtotal;
    @FXML private Label lblDeliveryFee;
    @FXML private Label lblTotal;
    @FXML private Label lblCartError;
    @FXML private Button btnPlaceOrder;

    private Restaurant currentRestaurant;
    private User currentUser;

    private final RestaurantService restaurantService = new RestaurantService(new RestaurantRepository());
    private final OrderService orderService = new OrderService(new OrderRepository());

    private final Map<MenuItem, Integer> cart = new HashMap<>();
    private final ObservableList<String> cartDisplayList = FXCollections.observableArrayList();
    private final PricingStrategy pricingStrategy = new NormalPricingStrategy();
    private final double defaultDeliveryDistance = 3.5;

    @FXML
    public void initialize() {
        cartListView.setItems(cartDisplayList);
    }

    public void initData(Restaurant restaurant, User user) {
        this.currentRestaurant = restaurant;
        this.currentUser = user;

        lblRestaurantName.setText(restaurant.getName());
        lblCuisine.setText(restaurant.isOpen() ? "OPEN" : "CLOSED");
        lblMinOrder.setText("Minimum Order: $10.00");

        loadMenu();
        updateCartSummary();
    }


    private void loadMenu() {
        menuItemsContainer.getChildren().clear();

        List<MenuItem> availableItems = restaurantService.getAvailableMenu(currentRestaurant.getId());

        if (availableItems == null || availableItems.isEmpty()) {
            Label emptyLbl = new Label("No items available currently.");
            emptyLbl.setStyle("-fx-text-fill: #94A3B8; -fx-font-style: italic; -fx-padding: 20;");
            menuItemsContainer.getChildren().add(emptyLbl);
            return;
        }

        for (MenuItem item : availableItems) {
            menuItemsContainer.getChildren().add(createItemCard(item));
        }
    }

    private HBox createItemCard(MenuItem item) {
        HBox card = new HBox(12);
        card.getStyleClass().add("menu-item-card");
        card.setAlignment(Pos.CENTER_LEFT);

        VBox info = new VBox(4);
        Label title = new Label(item.getName());
        title.getStyleClass().add("item-name");

        Label price = new Label(String.format("$%.2f", item.getPrice()));
        price.getStyleClass().add("item-price");
        info.getChildren().addAll(title, price);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Spinner<Integer> qtySpinner = new Spinner<>(1, 20, 1);
        qtySpinner.getStyleClass().add("custom-spinner");
        qtySpinner.setPrefWidth(70);

        Button btnAdd = new Button("Add");
        btnAdd.getStyleClass().add("btn-add-item");
        btnAdd.setOnAction(e -> addToCart(item, qtySpinner.getValue()));

        card.getChildren().addAll(info, spacer, qtySpinner, btnAdd);
        return card;
    }

    private void addToCart(MenuItem item, int quantity) {
        lblCartError.setText("");
        cart.put(item, cart.getOrDefault(item, 0) + quantity);
        refreshCartView();
    }

    private void refreshCartView() {
        cartDisplayList.clear();
        for (Map.Entry<MenuItem, Integer> entry : cart.entrySet()) {
            cartDisplayList.add(String.format("%s  x%d  —  $%.2f",
                    entry.getKey().getName(),
                    entry.getValue(),
                    entry.getKey().getPrice() * entry.getValue()));
        }
        updateCartSummary();
    }

    private void updateCartSummary() {
        double subtotal = cart.entrySet().stream()
                .mapToDouble(e -> e.getKey().getPrice() * e.getValue())
                .sum();

        double total = cart.isEmpty() ? 0.0 : pricingStrategy.calculateFinalPrice(subtotal,
                defaultDeliveryDistance
        );

        double deliveryFee = total - subtotal;

        lblSubtotal.setText(String.format("$%.2f", subtotal));
        lblDeliveryFee.setText(String.format("$%.2f", deliveryFee));
        lblTotal.setText(String.format("$%.2f", total));
    }

    @FXML
    private void handlePlaceOrder() {
        lblCartError.setText("");

        if (cart.isEmpty()) {
            lblCartError.setText("Order cannot be empty. Please select at least one item.");
            return;
        }

        List<OrderItem> orderItems = new ArrayList<>();

        for (Map.Entry<MenuItem, Integer> entry : cart.entrySet()) {
            orderItems.add(new OrderItem(entry.getKey(), entry.getValue()));
        }

        String address = (currentUser != null
                && currentUser.getAddress() != null
                && !currentUser.getAddress().trim().isEmpty())
                ? currentUser.getAddress()
                : "Downtown, Main Street, Nablus";

        try {
            Order placedOrder = orderService.createOrder(
                    currentUser,
                    currentRestaurant,
                    orderItems,
                    defaultDeliveryDistance,
                    address,
                    pricingStrategy
            );

            showSuccessAlert(placedOrder);
            ((Stage) btnPlaceOrder.getScene().getWindow()).close();

        } catch (IllegalArgumentException | IllegalStateException ex) {
            lblCartError.setText(ex.getMessage());
        }
    }
    private void showSuccessAlert(Order order) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Order Placed Successfully!");
        alert.setHeaderText("Bringo Food Delivery");
        alert.setContentText(String.format(
                "Order ID: %d\nRestaurant: %s\nStatus: %s\nTotal: $%.2f\nDelivery Address: %s",
                order.getOrderID(),
                order.getRestaurant().getName(),
                order.getOrderStatus(),
                order.getFinalPrice(),
                order.getDeliveryAddress()
        ));
        alert.showAndWait();
    }
}