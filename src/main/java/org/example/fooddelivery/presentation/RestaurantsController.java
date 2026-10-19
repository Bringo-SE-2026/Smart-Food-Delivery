package org.example.fooddelivery.presentation;

import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.service.RestaurantService;
import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

public class RestaurantsController implements UserAwareController {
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
    private final RestaurantService restaurantService = new RestaurantService(new RestaurantRepository());

    @FXML private void initialize() {
        sortComboBox.setItems(FXCollections.observableArrayList("Name A–Z", "Name Z–A"));
        sortComboBox.setValue("Name A–Z");
        applyFilters();
    }
    @Override public void setCurrentUser(User user) {
        currentUser = user;
        String address = user == null ? null : user.getAddress();
        locationButton.setText(address == null || address.isBlank() ? "Your Location" : address);
        locationButton.setTooltip(new Tooltip(address == null || address.isBlank()
                ? "Choose your delivery location on Home." : address));
    }
    @FXML private void handleSearch() { applyFilters(); }
    @FXML private void filterByCategory() {
        if (categoryGroup.getSelectedToggle() == null) categoryGroup.selectToggle(categoryAll);
        applyFilters();
    }
    private void applyFilters() {
        ToggleButton selected = (ToggleButton) categoryGroup.getSelectedToggle();
        List<Restaurant> restaurants = restaurantService.searchOpenRestaurants(
                searchField.getText(), selected == null ? "All" : selected.getText());
        Comparator<Restaurant> names = Comparator.comparing(Restaurant::getName, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
        if ("Name Z–A".equals(sortComboBox.getValue())) names = names.reversed();
        restaurants.sort(names);
        restaurantGrid.getChildren().clear();
        for (Restaurant restaurant : restaurants) restaurantGrid.getChildren().add(card(restaurant));
        noRestaurantsLabel.setVisible(restaurants.isEmpty());
        noRestaurantsLabel.setManaged(restaurants.isEmpty());
    }
    private HBox card(Restaurant restaurant) {
        HBox card = new HBox(10);
        card.setPrefSize(230, 134);
        card.setMinSize(230, 134);
        card.setMaxSize(230, 134);
        card.setPadding(new Insets(12));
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
        VBox details = new VBox(5);
        HBox.setHgrow(details, Priority.ALWAYS);
        details.setAlignment(Pos.TOP_LEFT);
        Label title = new Label(name);
        title.setMaxWidth(150);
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
        menu.setPrefSize(140, 28);
        menu.setDisable(count == 0);
        menu.setOnAction(event -> {
            try { CustomerNavigation.menu(menu, restaurant, currentUser); }
            catch (IOException e) { showError(e); }
        });
        details.getChildren().addAll(title, category, available, menu);
        card.getChildren().addAll(monogram, details);
        return card;
    }
    @FXML private void handleHome(ActionEvent event) {
        try { CustomerNavigation.home((Node) event.getSource(), currentUser); }
        catch (IOException e) { showError(e); }
    }
    @FXML private void handleProfile(ActionEvent event) {
        try { CustomerNavigation.profile((Node) event.getSource(), currentUser); }
        catch (IOException e) { showError(e); }
    }
    @FXML private void handleLogout(ActionEvent event) {
        try {
            CustomerNavigation.logout((Node) event.getSource());
            setCurrentUser(null);
        } catch (IOException e) { showError(e); }
    }
    private void showError(Exception error) {
        LOGGER.log(Level.WARNING, "Restaurant screen action failed", error);
        feedbackLabel.setText("Could not open this screen. Please try again.");
    }
}
