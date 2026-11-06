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
import java.util.UUID;

import javafx.event.EventHandler;
import javafx.stage.Window;
import javafx.stage.WindowEvent;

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

    private final CustomerServices customerServices = new CustomerServices();
    private boolean orderSubmitting;
    private boolean quoteAvailable;
    private String quoteFeedback;
    private String feedbackBeforeQuote;

    private final RestaurantRepository restaurantRepository = new RestaurantRepository();
    private final RestaurantService restaurantService = new RestaurantService(restaurantRepository);
    private final OrderService orderService = new OrderService(new OrderRepository());

    private final Map<MenuItem, Integer> cart = new LinkedHashMap<>();
    private final ObservableList<String> cartDisplayList = FXCollections.observableArrayList();
    private final PricingStrategy pricingStrategy = new NormalPricingStrategy();
    private String pendingSubmissionId;
    private String pendingSubmissionKey;
    private ShoppingCart.Snapshot pendingCheckoutSnapshot;
    private Window checkoutWindow;

    private final EventHandler<WindowEvent> checkoutCloseGuard = event -> {
        if (orderSubmitting) event.consume();
    };

    private void invalidatePendingSubmission() {
        pendingSubmissionId = null;
        pendingSubmissionKey = null;
        pendingCheckoutSnapshot = null;
        if (currentUser != null) {
            CustomerSession s = CustomerSession.forUser(currentUser);
            if (s != null && !s.isClosed()) {
                s.cart().invalidateCheckoutSubmission();
            }
        }
    }

    private static String buildAttemptKey(
            Restaurant restaurant, List<OrderItem> items, String cleanAddress) {
        StringBuilder sb = new StringBuilder();
        sb.append(restaurant != null ? restaurant.getId() : 0).append('|');
        sb.append(cleanAddress != null ? cleanAddress : "").append('|');
        if (items != null) {
            for (OrderItem oi : items) {
                if (oi != null && oi.getMenuItem() != null) {
                    sb.append(oi.getMenuItem().getId())
                            .append(':')
                            .append(oi.getQuantity())
                            .append(':')
                            .append(oi.getMenuItem().getPrice())
                            .append(';');
                }
            }
        }
        return sb.toString();
    }

    private ShoppingCart.Snapshot resolveMenuCheckoutSnapshot(
            List<OrderItem> orderItems, String cleanAddress, CustomerSession session) {
        String attemptKey = buildAttemptKey(currentRestaurant, orderItems, cleanAddress);
        if (pendingCheckoutSnapshot != null
                && pendingSubmissionId != null
                && attemptKey.equals(pendingSubmissionKey)) {
            return pendingCheckoutSnapshot;
        }
        if (session != null
                && !session.isClosed()
                && !session.cart().isEmpty()
                && session.cart().restaurant() != null
                && currentRestaurant != null
                && session.cart().restaurant().getId() == currentRestaurant.getId()) {
            pendingCheckoutSnapshot =
                    session.cart().checkoutSnapshot(cleanAddress, "Standard", null);
            pendingSubmissionId = pendingCheckoutSnapshot.submissionId();
        } else {
            pendingSubmissionId = UUID.randomUUID().toString();
            pendingCheckoutSnapshot =
                    new ShoppingCart.Snapshot(currentRestaurant, orderItems, pendingSubmissionId);
        }
        pendingSubmissionKey = attemptKey;
        return pendingCheckoutSnapshot;
    }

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
        this.orderPlaced = false;
        this.orderSubmitting = false;
        invalidatePendingSubmission();

        lblRestaurantName.setText(restaurant.getName());
        lblCuisine.setText(restaurant.isOpen() ? "OPEN" : "CLOSED");
        lblMinOrder.setText("Minimum Order: $10.00");

        if (javafx.application.Platform.isFxApplicationThread()) {
            javafx.concurrent.Task<List<MenuItem>> loadTask = new javafx.concurrent.Task<>() {
                @Override
                protected List<MenuItem> call() {
                    restaurantRepository.syncFromDatabase();
                    return restaurantService.getAvailableMenu(currentRestaurant.getId());
                }
            };
            loadTask.setOnSucceeded(e -> {
                Restaurant live = restaurantRepository.findById(currentRestaurant.getId());
                if (live != null) {
                    currentRestaurant = live;
                    lblCuisine.setText(currentRestaurant.isOpen() ? "OPEN" : "CLOSED");
                }
                renderMenuItems(loadTask.getValue());
                syncFromSharedCart();
                refreshCartView();
            });
            loadTask.setOnFailed(e -> {
                loadMenu();
                syncFromSharedCart();
                refreshCartView();
                lblCartError.setText(UserErrorMessages.message(
                        loadTask.getException(), UserErrorMessages.Operation.LOAD));
            });
            Thread thread = new Thread(loadTask, "bringo-menu-load");
            thread.setDaemon(true);
            thread.start();
        } else {
            restaurantRepository.syncFromDatabase();
            Restaurant live = restaurantRepository.findById(currentRestaurant.getId());
            if (live != null) {
                currentRestaurant = live;
                lblCuisine.setText(currentRestaurant.isOpen() ? "OPEN" : "CLOSED");
            }
            loadMenu();
            syncFromSharedCart();
            refreshCartView();
        }
    }

    private void syncFromSharedCart() {
        cart.clear();
        if (currentUser == null || currentRestaurant == null) return;
        CustomerSession session = CustomerSession.forUser(currentUser);
        if (session == null || session.cart().isEmpty() || session.cart().restaurant() == null) return;
        if (session.cart().restaurant().getId() != currentRestaurant.getId()) return;

        List<MenuItem> availableItems = restaurantService.getAvailableMenu(currentRestaurant.getId());
        for (ShoppingCart.Line line : session.cart().lines()) {
            MenuItem matched = availableItems.stream()
                    .filter(m -> m.getId() == line.itemId())
                    .findFirst()
                    .orElse(new MenuItem(line.itemId(), line.name(), line.unitPrice(), true));
            cart.put(matched, line.quantity());
        }
    }

    private void loadMenu() {
        List<MenuItem> availableItems = restaurantService.getAvailableMenu(currentRestaurant.getId());
        renderMenuItems(availableItems);
    }

    private void renderMenuItems(List<MenuItem> availableItems) {
        menuItemsContainer.getChildren().clear();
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
        if (orderSubmitting || orderPlaced) return;
        lblCartError.setText("");
        try {
            CustomerSession.addItemForUser(currentUser, currentRestaurant, item, quantity, false);
            invalidatePendingSubmission();
        } catch (IllegalStateException conflictEx) {
            String conflictMessage = UserErrorMessages.message(conflictEx, UserErrorMessages.Operation.CART);
            if ("Your cart contains items from another restaurant. Clear it first to switch.".equals(conflictMessage)
                    && javafx.application.Platform.isFxApplicationThread()) {
                if (CartReplacementDialog.confirm(lblCartError.getScene().getWindow())) {
                    try {
                        CustomerSession.addItemForUser(currentUser, currentRestaurant, item, quantity, true);
                        invalidatePendingSubmission();
                    } catch (RuntimeException retryEx) {
                        lblCartError.setText(UserErrorMessages.message(retryEx, UserErrorMessages.Operation.CART));
                    }
                } else {
                    lblCartError.setText(conflictMessage);
                }
            } else {
                lblCartError.setText(conflictMessage);
            }
        } catch (RuntimeException ex) {
            lblCartError.setText(UserErrorMessages.message(ex, UserErrorMessages.Operation.CART));
        }
        syncFromSharedCart();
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

        lblSubtotal.setText(String.format(Locale.US, "$%.2f", subtotal));
        try {
            CustomerServices.Quote quote = cart.isEmpty() ? new CustomerServices.Quote(0, 0, 0)
                    : customerServices.quote(currentRestaurant, subtotal, currentUser, "Standard",
                    currentUser != null ? currentUser.getAddress() : null);
            lblDeliveryFee.setText(String.format(Locale.US, "$%.2f", quote.deliveryFee()));
            lblTotal.setText(String.format(Locale.US, "$%.2f", quote.total()));
            quoteAvailable = true;
            showQuoteError(null);
        } catch (CustomerServices.QuoteUnavailableException ex) {
            quoteAvailable = false;
            lblDeliveryFee.setText("—");
            lblTotal.setText("—");
            showQuoteError(UserErrorMessages.message(ex, UserErrorMessages.Operation.QUOTE));
        }
        btnPlaceOrder.setDisable(cart.isEmpty() || subtotal < OrderService.MINIMUM_ORDER_VALUE
                || !quoteAvailable || orderPlaced || orderSubmitting);
    }
    private void showQuoteError(String error) {
        String feedback = lblCartError.getText();
        if (quoteFeedback != null && quoteFeedback.equals(feedback)) feedback = feedbackBeforeQuote;
        quoteFeedback = null;
        feedbackBeforeQuote = null;
        if (error != null) {
            feedbackBeforeQuote = feedback == null ? "" : feedback;
            quoteFeedback = feedbackBeforeQuote.isBlank() ? error : feedbackBeforeQuote + " " + error;
            feedback = quoteFeedback;
        }
        lblCartError.setText(feedback);
    }

    private void setSubmitting(boolean submitting) {
        orderSubmitting = submitting;
        menuItemsContainer.setDisable(submitting);
        updateCartSummary();
        if (submitting && btnPlaceOrder.getScene() != null) {
            checkoutWindow = btnPlaceOrder.getScene().getWindow();
            if (checkoutWindow != null) {
                checkoutWindow.addEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, checkoutCloseGuard);
            }
        } else if (checkoutWindow != null) {
            checkoutWindow.removeEventFilter(WindowEvent.WINDOW_CLOSE_REQUEST, checkoutCloseGuard);
            checkoutWindow = null;
        }
    }

    @FXML
    private void handlePlaceOrder() {
        if (orderPlaced || orderSubmitting) return;
        updateCartSummary();

        if (cart.isEmpty()) {
            lblCartError.setText("Please select at least one item.");
            return;
        }

        if (currentUser == null) {
            lblCartError.setText("Your session is unavailable. Please sign in again.");
            return;
        }

        if (!quoteAvailable) return;
        if (cart.entrySet().stream().mapToDouble(e -> e.getKey().getPrice() * e.getValue()).sum()
                < OrderService.MINIMUM_ORDER_VALUE) {
            lblCartError.setText("Minimum order is $10.00.");
            return;
        }
        String address = currentUser.getAddress();
        if (address == null || address.isBlank()) {
            lblCartError.setText("Choose your delivery location on Home before placing an order.");
            return;
        }
        String cleanAddress = address.trim();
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
        CustomerSession session = CustomerSession.forUser(currentUser);
        CustomerServices activeServices = session != null ? session.services() : customerServices;
        ShoppingCart.Snapshot snapshot =
                resolveMenuCheckoutSnapshot(orderItems, cleanAddress, session);
        setSubmitting(true);
        if (!javafx.application.Platform.isFxApplicationThread()) {
            Order placedOrder = null;
            try {
                placedOrder = activeServices.checkout(
                        currentUser, snapshot, cleanAddress, "Standard", null, snapshot.submissionId());
                String warning = activeServices.consumeLastCheckoutWarning();
                orderPlaced = true;
                setSubmitting(false);
                invalidatePendingSubmission();
                CustomerSession.clearForUser(currentUser);
                successController.setOrder(placedOrder, warning);
                confirmation.showAndWait();
                menuStage.close();
            } catch (RuntimeException e) {
                LOGGER.log(Level.SEVERE, "Order action failed", e);
                if (orderPlaced) {
                    lblCartError.setText("Order #" + placedOrder.getOrderID()
                            + " was placed. Please do not submit it again.");
                } else {
                    lblCartError.setText(UserErrorMessages.message(e, UserErrorMessages.Operation.CHECKOUT));
                    setSubmitting(false);
                }
            }
            return;
        }
        javafx.concurrent.Task<Order> placeTask = new javafx.concurrent.Task<>() {
            @Override
            protected Order call() {
                return activeServices.checkout(
                        currentUser, snapshot, cleanAddress, "Standard", null, snapshot.submissionId());
            }
        };
        placeTask.setOnSucceeded(ev -> {
            Order placedOrder = placeTask.getValue();
            String warning = activeServices.consumeLastCheckoutWarning();
            orderPlaced = true;
            setSubmitting(false);
            invalidatePendingSubmission();
            CustomerSession.clearForUser(currentUser);
            try {
                successController.setOrder(placedOrder, warning);
                confirmation.showAndWait();
                menuStage.close();
            } catch (RuntimeException ex) {
                LOGGER.log(Level.WARNING, "Could not display the saved order", ex);
                lblCartError.setText("Order #" + placedOrder.getOrderID()
                        + " was saved. Open My Orders to view it."
                        + (warning == null ? "" : " " + warning));
            }
        });
        placeTask.setOnFailed(ev -> {
            Throwable e = placeTask.getException();
            LOGGER.log(Level.SEVERE, "Order action failed", e);
            lblCartError.setText(UserErrorMessages.message(e, UserErrorMessages.Operation.CHECKOUT));
            setSubmitting(false);
        });
        Thread thread = new Thread(placeTask, "bringo-place-order");
        thread.setDaemon(true);
        thread.start();
    }
}
