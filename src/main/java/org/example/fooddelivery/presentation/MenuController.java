package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderItem;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.service.CustomerServices;
import org.example.fooddelivery.service.OrderService;
import org.example.fooddelivery.service.RestaurantService;
import org.example.fooddelivery.service.ShoppingCart;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.example.fooddelivery.service.observer.DriverNotifier;
import org.example.fooddelivery.service.observer.RestaurantNotifier;

import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Modality;
import java.io.IOException;
import java.util.logging.Level;
import java.util.logging.Logger;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MenuController {
    private static final Logger LOGGER = Logger.getLogger(MenuController.class.getName());
    private boolean orderPlaced;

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

    private final RestaurantRepository restaurantRepository = new RestaurantRepository();
    private final RestaurantService restaurantService = new RestaurantService(restaurantRepository);
    private final OrderService orderService = new OrderService(new OrderRepository());

    private final Map<MenuItem, Integer> cart = new LinkedHashMap<>();
    private final ObservableList<String> cartDisplayList = FXCollections.observableArrayList();
    private final PricingStrategy pricingStrategy = new NormalPricingStrategy();

    @FXML
    public void initialize() {
        restaurantRepository.syncFromDatabase();
        cartListView.setItems(cartDisplayList);
        orderService.addObserver(new CustomerNotifier());
        orderService.addObserver(new RestaurantNotifier());
        orderService.addObserver(new DriverNotifier());
    }

    public void initData(Restaurant restaurant, User user) {
        this.currentRestaurant = restaurant;
        this.currentUser = user;

        lblRestaurantName.setText(restaurant.getName());
        lblCuisine.setText(restaurant.isOpen() ? "OPEN" : "CLOSED");
        lblMinOrder.setText("Minimum Order: $10.00");

        loadMenu();
        syncFromSharedCart();
        refreshCartView();
    }

    private void syncFromSharedCart() {
        cart.clear();
        if (currentUser == null || currentRestaurant == null) return;
        CustomerSession session = CustomerSession.forUser(currentUser);
        if (session == null || session.cart().isEmpty() || session.cart().restaurant() == null) return;
        if (session.cart().restaurant().getId() != currentRestaurant.getId()) return;

        List<MenuItem> availableItems = restaurantService.getAvailableMenu(currentRestaurant.getId());
        for (ShoppingCart.Line line : session.cart().lines()) {
            availableItems.stream()
                    .filter(m -> m.getId() == line.itemId() && m.isAvailable())
                    .findFirst()
                    .ifPresent(matched -> cart.put(matched, line.quantity()));
        }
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

        Label price = new Label(String.format(Locale.US, "$%.2f", item.getPrice()));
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
        CustomerSession.addItemForUser(currentUser, currentRestaurant, item, quantity);
        syncFromSharedCart();
        if (cart.isEmpty()) {
            cart.put(item, cart.getOrDefault(item, 0) + quantity);
        }
        refreshCartView();
    }

    private void refreshCartView() {
        cartDisplayList.clear();
        for (Map.Entry<MenuItem, Integer> entry : cart.entrySet()) {
            cartDisplayList.add(String.format(Locale.US, "%s  x%d  —  $%.2f",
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

        double deliveryDistance = CustomerServices.calculateDeliveryDistance(currentUser, currentRestaurant);
        double total = cart.isEmpty() ? 0.0 : pricingStrategy.calculateFinalPrice(
                subtotal,
                deliveryDistance
        );

        double deliveryFee = total - subtotal;

        lblSubtotal.setText(String.format(Locale.US, "$%.2f", subtotal));
        lblDeliveryFee.setText(String.format(Locale.US, "$%.2f", deliveryFee));
        lblTotal.setText(String.format(Locale.US, "$%.2f", total));
        btnPlaceOrder.setDisable(cart.isEmpty() || orderPlaced);
    }

    @FXML
    private void handlePlaceOrder() {
        if (orderPlaced) return;
        lblCartError.setText("");
        if (cart.isEmpty()) {
            lblCartError.setText("Please select at least one item.");
            return;
        }
        if (currentUser == null) {
            lblCartError.setText("Your session is unavailable. Please sign in again.");
            return;
        }
        String address = currentUser.getAddress();
        if (address == null || address.isBlank()) {
            lblCartError.setText("Choose your delivery location on Home before placing an order.");
            return;
        }
        List<OrderItem> orderItems = new ArrayList<>();
        for (Map.Entry<MenuItem, Integer> entry : cart.entrySet()) {
            orderItems.add(new OrderItem(entry.getKey(), entry.getValue()));
        }
        final Parent successRoot;
        final OrderSuccessController successController;
        final Stage confirmation;
        final Stage menuStage = (Stage) btnPlaceOrder.getScene().getWindow();
        try {
            FXMLLoader loader = new FXMLLoader(CustomerNavigation.resource("OrderSuccess.fxml"));
            successRoot = loader.load();
            successController = loader.getController();
            confirmation = new Stage();
            confirmation.initOwner(menuStage);
            confirmation.initModality(Modality.WINDOW_MODAL);
            confirmation.setTitle("BRINGO - Order Placed");
            confirmation.setMinWidth(560);
            confirmation.setMinHeight(440);
            confirmation.setResizable(true);
            confirmation.setScene(new Scene(successRoot, 680, 540));
        } catch (IOException | RuntimeException e) {
            LOGGER.log(Level.SEVERE, "Could not prepare order confirmation", e);
            lblCartError.setText("Could not open the confirmation screen. No order was placed.");
            return;
        }
        btnPlaceOrder.setDisable(true);
        Order placedOrder = null;

        try {
            double deliveryDistance = CustomerServices.calculateDeliveryDistance(currentUser, currentRestaurant, address);
            placedOrder = orderService.createOrder(currentUser, currentRestaurant, orderItems,
                    deliveryDistance, address.trim(), pricingStrategy);
            orderPlaced = true;
            CustomerSession.clearForUser(currentUser);
            successController.setOrder(placedOrder);
            confirmation.showAndWait();
            menuStage.close();
        } catch (RuntimeException e) {
            LOGGER.log(Level.SEVERE, "Order action failed", e);
            if (orderPlaced) {
                lblCartError.setText("Order #" + placedOrder.getOrderID()
                        + " was placed. Please do not submit it again.");
            } else {
                lblCartError.setText(e.getMessage() == null
                        ? "Could not place your order. Please try again." : e.getMessage());
                btnPlaceOrder.setDisable(false);
            }
        }
    }
}
