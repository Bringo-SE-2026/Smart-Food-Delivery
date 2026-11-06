package org.example.fooddelivery.presentation;

import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Stage;

import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.service.GeocodingService;
import org.example.fooddelivery.service.RestaurantService;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

public class RestaurantsController extends CustomerPageController {
    private static final Logger LOGGER = Logger.getLogger(RestaurantsController.class.getName());
    @FXML private Button locationButton;
    @FXML private TextField searchField;
    @FXML private ToggleGroup categoryGroup;
    @FXML private ToggleButton categoryAll;
    @FXML private ComboBox<String> sortComboBox;
    @FXML private FlowPane restaurantGrid;
    @FXML private Label noRestaurantsLabel;
    @FXML private Label feedbackLabel;
    private User currentUser;
    private final RestaurantRepository restaurantRepository = new RestaurantRepository();
    private RestaurantService restaurantService = new RestaurantService(restaurantRepository);

    @FXML
    private void initialize() {
        sortComboBox.setItems(FXCollections.observableArrayList("Name A–Z", "Name Z–A"));
        sortComboBox.setValue("Name A–Z");
        if (session != null) {
            applyFilters();
        }
    }

    @Override
    protected void onSessionReady() {
        currentUser = session.user();
        restaurantService = session.services().restaurants();
        String address = currentUser == null ? null : currentUser.getAddress();
        locationButton.setText(address == null || address.isBlank() ? "Your Location" : address);
        locationButton.setTooltip(new Tooltip(address == null || address.isBlank()
                ? "Choose your delivery location on Home." : address));
        applyFilters();
    }

    @FXML
    private void handleSearch() {
        applyFilters();
    }

    @FXML
    private void filterByCategory() {
        if (categoryGroup.getSelectedToggle() == null) categoryGroup.selectToggle(categoryAll);
        applyFilters();
    }

    private void applyFilters() {
        ToggleButton selected = (ToggleButton) categoryGroup.getSelectedToggle();
        String query = searchField != null ? searchField.getText() : "";
        String cat = selected == null ? "All" : selected.getText();
        String sortOrder = sortComboBox != null ? sortComboBox.getValue() : "Name A–Z";
        read(
                () -> {
                    RestaurantService activeService = session != null
                            ? session.services().restaurants()
                            : restaurantService;
                    if (session == null) {
                        restaurantRepository.syncFromDatabase();
                    }
                    List<Restaurant> restaurants = activeService.searchOpenRestaurants(query, cat);
                    Comparator<Restaurant> names = Comparator.comparing(
                            Restaurant::getName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
                    if ("Name Z–A".equals(sortOrder)) names = names.reversed();
                    restaurants.sort(names);
                    return restaurants;
                },
                restaurants -> {
                    restaurantGrid.getChildren().clear();
                    for (Restaurant restaurant : restaurants) restaurantGrid.getChildren().add(card(restaurant));
                    noRestaurantsLabel.setVisible(restaurants.isEmpty());
                    noRestaurantsLabel.setManaged(restaurants.isEmpty());
                },
                this::showError);
    }

    private HBox card(Restaurant restaurant) {
        HBox card = new HBox(12);
        card.setPrefWidth(250);
        card.setMinWidth(230);
        card.setMaxWidth(280);
        card.setPadding(new Insets(14));
        card.getStyleClass().add("restaurant-card");
        StackPane monogram = new StackPane();
        monogram.getStyleClass().add("restaurant-monogram");
        monogram.setMinSize(44, 44);
        monogram.setMaxSize(44, 44);
        String name = restaurant.getName();
        Label initial = new Label(name == null || name.isBlank() ? "?"
                : new String(Character.toChars(name.codePointAt(0))).toUpperCase(Locale.ROOT));
        initial.getStyleClass().add("restaurant-initial");
        monogram.getChildren().add(initial);
        VBox details = new VBox(6);
        HBox.setHgrow(details, Priority.ALWAYS);
        details.setMinWidth(0);
        details.setAlignment(Pos.TOP_LEFT);
        Label title = new Label(name);
        title.setMaxWidth(Double.MAX_VALUE);
        title.setWrapText(true);
        title.setTooltip(new Tooltip(name));
        title.getStyleClass().add("actual-restaurant-name");
        Label category = new Label(restaurant.getCategory() == null || restaurant.getCategory().isBlank()
                ? "Uncategorized" : restaurant.getCategory());
        category.getStyleClass().add("cuisine");
        int count = restaurantService.getAvailableMenu(restaurant.getId()).size();
        Label available = new Label(count == 1 ? "1 item available" : count + " items available");
        available.getStyleClass().add("availability-label");
        Button menu = new Button("View Menu");
        menu.getStyleClass().add("menu-button");
        menu.setMaxWidth(Double.MAX_VALUE);
        menu.setPrefHeight(30);
        menu.setDisable(count == 0);
        menu.setOnAction(event -> {
            try {
                CustomerNavigation.menu(menu, restaurant, currentUser);
            } catch (IOException e) {
                showError(e);
            }
        });
        details.getChildren().addAll(title, category, available, menu);
        card.getChildren().addAll(monogram, details);
        return card;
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
            locationButton.setText("Loading location...");
            locationButton.setDisable(true);
            Task<String> task = new Task<>() {
                @Override
                protected String call() {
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
            task.setOnSucceeded(event -> {
                if (currentUser != selectedUser) return;
                selectedUser.setLatitude(latitude);
                selectedUser.setLongitude(longitude);
                selectedUser.setAddress(task.getValue());
                locationButton.setText(task.getValue());
                locationButton.setTooltip(new Tooltip(task.getValue()));
                locationButton.setDisable(false);
                feedbackLabel.setText("Delivery location updated to " + task.getValue() + ".");
            });
            task.setOnFailed(event -> {
                if (currentUser != selectedUser) return;
                locationButton.setText("Location unavailable");
                locationButton.setDisable(false);
                feedbackLabel.setText(UserErrorMessages.message(task.getException(), UserErrorMessages.Operation.LOCATION));
            });
            Thread thread = new Thread(task, "bringo-restaurants-location");
            thread.setDaemon(true);
            thread.start();
        } catch (IOException e) {
            showError(e);
        }
    }

    private void showError(Throwable error) {
        LOGGER.log(Level.WARNING, "Restaurant screen action failed", error);
        feedbackLabel.setText(UserErrorMessages.message(error, UserErrorMessages.Operation.LOAD));
    }
}
