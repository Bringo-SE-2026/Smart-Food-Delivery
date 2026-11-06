package org.example.fooddelivery.presentation;

import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.service.GeocodingService;
import org.example.fooddelivery.service.RestaurantService;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;

public class CustomerDashboardController extends CustomerPageController implements Initializable {

    private static final Logger LOGGER =
            Logger.getLogger(CustomerDashboardController.class.getName());

    @FXML private Label welcomeLabel;
    @FXML private Button locationButton;
    @FXML private TextField searchField;

    @FXML private ToggleGroup categoryGroup;
    @FXML private ToggleButton categoryAll;
    @FXML private FlowPane homeRestaurantGrid;

    @FXML private Pane restaurantCard1;
    @FXML private Label restaurantName1;
    @FXML private Label statusBadge1;
    @FXML private Label cuisine1;
    @FXML private Label availableCount1;

    @FXML private Pane restaurantCard2;
    @FXML private Label restaurantName2;
    @FXML private Label statusBadge2;
    @FXML private Label cuisine2;
    @FXML private Label availableCount2;

    @FXML private Pane restaurantCard3;
    @FXML private Label restaurantName3;
    @FXML private Label statusBadge3;
    @FXML private Label cuisine3;
    @FXML private Label availableCount3;

    @FXML private Pane restaurantCard4;
    @FXML private Label restaurantName4;
    @FXML private Label statusBadge4;
    @FXML private Label cuisine4;
    @FXML private Label availableCount4;

    @FXML private Label noRestaurantsLabel;
    @FXML private Label activeOrdersCount;
    @FXML private Label completedOrdersCount;

    private RestaurantService restaurantService;
    private User currentUser;

    private Task<String> locationTask;
    private List<Restaurant> displayedRestaurants = new ArrayList<>();

    @Override
    protected void onSessionReady() {
        applyUser(session.user());
    }

    private void applyUser(User user) {
        cancelLocationLookup();
        this.currentUser = user;
        welcomeLabel.setTooltip(null);
        locationButton.setTooltip(null);

        if (user == null) {
            welcomeLabel.setText("Welcome back!");
            locationButton.setText("Your Location");
            return;
        }

        String name = user.getFullName();
        if (name == null || name.isBlank()) {
            name = user.getUsername();
        }

        welcomeLabel.setText(name == null || name.isBlank() ? "Welcome back!" : "Welcome back, " + name + "!");
        if (name != null && !name.isBlank()) {
            welcomeLabel.setTooltip(new Tooltip(name));
        }

        String address = user.getAddress();
        if (address != null && !address.isBlank()) {
            locationButton.setText(address);
            locationButton.setTooltip(new Tooltip(address));
        } else {
            locationButton.setText("Your Location");
        }

        refreshOrderCounts(user);
        loadOpenRestaurants();
    }

    private void refreshOrderCounts(User user) {
        if (session != null && user != null && activeOrdersCount != null && completedOrdersCount != null) {
            read(
                    () -> session.services().customerOrders().list(user),
                    userOrders -> {
                        long active = userOrders.stream()
                                .filter(o -> o.getOrderStatus() != OrderStatus.DELIVERED && o.getOrderStatus() != OrderStatus.CANCELLED)
                                .count();
                        long completed = userOrders.stream()
                                .filter(o -> o.getOrderStatus() == OrderStatus.DELIVERED)
                                .count();
                        activeOrdersCount.setText(Long.toString(active));
                        completedOrdersCount.setText(Long.toString(completed));
                        activeOrdersCount.setTooltip(null);
                        completedOrdersCount.setTooltip(null);
                    },
                    error -> {
                        String message = errorMessage(error, UserErrorMessages.Operation.LOAD);
                        activeOrdersCount.setText("—");
                        completedOrdersCount.setText("—");
                        activeOrdersCount.setTooltip(new Tooltip(message));
                        completedOrdersCount.setTooltip(new Tooltip(message));
                    });
        }
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        RestaurantRepository repo = new RestaurantRepository();
        restaurantService = new RestaurantService(repo);
        if (session != null) {
            loadOpenRestaurants();
        }
    }

    private void loadOpenRestaurants() {
        read(
                () -> {
                    if (session != null) {
                        restaurantService = session.services().restaurants();
                    }
                    return restaurantService.getOpenRestaurants();
                },
                this::displayRestaurants,
                e -> {
                    LOGGER.log(Level.WARNING, "Error loading restaurants", e);
                    displayRestaurants(new ArrayList<>());
                    noRestaurantsLabel.setText(errorMessage(e, UserErrorMessages.Operation.LOAD));
                });
    }

    private void displayRestaurants(List<Restaurant> restaurants) {
        displayedRestaurants = new ArrayList<>(restaurants);

        Pane[] cards = {
                restaurantCard1, restaurantCard2,
                restaurantCard3, restaurantCard4
        };

        Label[] names = {
                restaurantName1, restaurantName2,
                restaurantName3, restaurantName4
        };

        Label[] badges = {
                statusBadge1, statusBadge2,
                statusBadge3, statusBadge4
        };

        Label[] cuisines = {
                cuisine1, cuisine2,
                cuisine3, cuisine4
        };

        Label[] availableCounts = {
                availableCount1, availableCount2,
                availableCount3, availableCount4
        };

        for (int i = 0; i < cards.length; i++) {
            boolean visible = i < displayedRestaurants.size();

            if (cards[i] != null) {
                cards[i].setVisible(visible);
                cards[i].setManaged(visible);
            }

            if (visible && names[i] != null) {
                Restaurant restaurant = displayedRestaurants.get(i);

                names[i].setText(restaurant.getName());
                badges[i].setText("Open");

                String category = restaurant.getCategory();
                cuisines[i].setText(category != null ? category : "Uncategorized");

                int count = restaurantService
                        .getAvailableMenu(restaurant.getId())
                        .size();

                availableCounts[i].setText(
                        count == 1
                                ? "1 item available"
                                : count + " items available"
                );
            }
        }

        if (homeRestaurantGrid != null) {
            homeRestaurantGrid.getChildren().removeIf(node -> "dynamic-home-card".equals(node.getUserData()));
            for (int i = cards.length; i < displayedRestaurants.size(); i++) {
                Restaurant extra = displayedRestaurants.get(i);
                VBox extraCard = buildDynamicRestaurantCard(extra);
                extraCard.setUserData("dynamic-home-card");
                homeRestaurantGrid.getChildren().add(extraCard);
            }
        }

        boolean noResults = displayedRestaurants.isEmpty();
        noRestaurantsLabel.setVisible(noResults);
        noRestaurantsLabel.setManaged(noResults);
    }

    private VBox buildDynamicRestaurantCard(Restaurant restaurant) {
        VBox card = new VBox(10);
        card.setPrefWidth(260);
        card.setMinWidth(220);
        card.setMaxWidth(260);
        card.getStyleClass().add("restaurant-card");

        StackPane symbol = new StackPane(new UiIcon("utensils", 22));
        symbol.getStyleClass().add("restaurant-symbol");

        Label nameLbl = new Label(restaurant.getName());
        nameLbl.setWrapText(true);
        nameLbl.setMaxWidth(Double.MAX_VALUE);
        nameLbl.setMinWidth(0);
        nameLbl.getStyleClass().add("item-heading");

        String category = restaurant.getCategory() != null ? restaurant.getCategory() : "Uncategorized";
        Label cuisineLbl = new Label(category);
        cuisineLbl.getStyleClass().add("muted");

        VBox info = new VBox(4, nameLbl, cuisineLbl);
        info.setMinWidth(0);
        HBox.setHgrow(info, Priority.ALWAYS);

        Label badge = new Label("Open");
        badge.getStyleClass().addAll("status-badge", "status-delivered");

        HBox top = new HBox(12, symbol, info, badge);
        top.setAlignment(Pos.CENTER_LEFT);

        int count = restaurantService.getAvailableMenu(restaurant.getId()).size();
        Label availLbl = new Label(count == 1 ? "1 item available" : count + " items available");
        availLbl.getStyleClass().add("availability-label");
        availLbl.setMaxWidth(Double.MAX_VALUE);

        Button menuBtn = new Button("View Menu");
        menuBtn.getStyleClass().add("menu-button");
        menuBtn.setMaxWidth(Double.MAX_VALUE);
        menuBtn.setOnAction(e -> openMenuDialog(restaurant));

        card.getChildren().addAll(top, availLbl, menuBtn);
        return card;
    }

    @FXML
    public void handleSearch(ActionEvent event) {
        applyFilters();
    }

    @FXML
    public void filterByCategory(ActionEvent event) {
        if (categoryGroup.getSelectedToggle() == null) {
            categoryGroup.selectToggle(categoryAll);
        }
        applyFilters();
    }

    private void applyFilters() {
        ToggleButton category = (ToggleButton) categoryGroup.getSelectedToggle();
        displayRestaurants(restaurantService.searchOpenRestaurants(searchField.getText(),
                category == null ? "All" : category.getText()));
    }

    @FXML
    public void handleOpenMenu(ActionEvent event) {
        int selectedIndex = getCardIndexFromSource((Node) event.getSource());

        if (selectedIndex >= 0 && selectedIndex < displayedRestaurants.size()) {
            Restaurant restaurant = displayedRestaurants.get(selectedIndex);
            openMenuDialog(restaurant);
        }
    }

    private int getCardIndexFromSource(Node node) {
        Node current = node;

        while (current != null) {
            if (current == restaurantCard1) return 0;
            if (current == restaurantCard2) return 1;
            if (current == restaurantCard3) return 2;
            if (current == restaurantCard4) return 3;

            current = current.getParent();
        }

        return -1;
    }

    private void openMenuDialog(Restaurant restaurant) {
        try {
            CustomerNavigation.menu(welcomeLabel, restaurant, currentUser);
            refreshOrderCounts(currentUser);
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Failed to open restaurant menu", e);
            CustomerNavigation.showError(welcomeLabel, "Could not open the restaurant menu. Please try again.");
        }
    }

    @Override
    @FXML
    public void handleLogout(ActionEvent event) {
        cancelLocationLookup();
        super.handleLogout(event);
    }

    @FXML
    private void handleOrderNow(ActionEvent event) {
        cancelLocationLookup();
        handleRestaurants(event);
    }

    @FXML
    private void handleLocation() {
        if (currentUser == null) return;
        try {
            FXMLLoader loader = new FXMLLoader(CustomerNavigation.resource("MapDialog.fxml"));
            Parent root = loader.load();
            MapDialogController controller = loader.getController();
            Stage stage = new Stage();
            stage.setTitle("Select Delivery Location");
            stage.setMinWidth(520);
            stage.setMinHeight(420);
            stage.setResizable(true);
            stage.setScene(new Scene(root, 650, 520));
            stage.initOwner(locationButton.getScene().getWindow());
            stage.initModality(Modality.WINDOW_MODAL);
            controller.setDialogStage(stage);
            stage.showAndWait();
            if (!controller.isConfirmed() || controller.getLatitude() == null
                    || controller.getLongitude() == null) return;

            final User selectedUser = currentUser;
            final double latitude = controller.getLatitude();
            final double longitude = controller.getLongitude();
            cancelLocationLookup();
            locationButton.setText("Loading location...");
            locationButton.setDisable(true);
            Task<String> task = new Task<>() {
                @Override protected String call() {
                    String resolved = GeocodingService.getAddressFromCoordinates(latitude, longitude);
                    User draft = new User(
                            selectedUser.getUsername(),
                            selectedUser.getPassword(),
                            selectedUser.getRole(),
                            selectedUser.getFullName(),
                            selectedUser.getPhone(),
                            latitude,
                            longitude);
                    draft.setAddress(resolved);
                    UserRepository repo = session != null ? session.services().users() : new UserRepository();
                    repo.updateUser(draft);
                    return resolved;
                }
            };
            locationTask = task;
            task.setOnSucceeded(event -> {
                if (locationTask != task || currentUser != selectedUser) return;
                selectedUser.setLatitude(latitude);
                selectedUser.setLongitude(longitude);
                selectedUser.setAddress(task.getValue());
                locationButton.setText(task.getValue());
                locationButton.setTooltip(new Tooltip(task.getValue()));
                locationButton.setDisable(false);
                locationTask = null;
            });
            task.setOnFailed(event -> {
                if (locationTask != task || currentUser != selectedUser) return;
                locationButton.setText("Location unavailable");
                locationButton.setDisable(false);
                locationTask = null;
                locationButton.setTooltip(new Tooltip(UserErrorMessages.message(task.getException(), UserErrorMessages.Operation.LOCATION)));
                LOGGER.log(Level.WARNING, "Failed to get location address", task.getException());
            });
            Thread thread = new Thread(task, "bringo-location");
            thread.setDaemon(true);
            thread.start();
        } catch (IOException e) {
            LOGGER.log(Level.WARNING, "Failed to open map", e);
            CustomerNavigation.showError(locationButton, "Unable to open the location map.");
        }
    }

    private void cancelLocationLookup() {
        locationTask = null;
        if (locationButton != null) {
            String address = currentUser == null ? null : currentUser.getAddress();
            locationButton.setText(address == null || address.isBlank() ? "Your Location" : address);
            locationButton.setDisable(false);
        }
    }

    @Override
    public void dispose() {
        cancelLocationLookup();
        super.dispose();
    }
}