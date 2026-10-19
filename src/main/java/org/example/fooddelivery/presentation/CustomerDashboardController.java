package org.example.fooddelivery.presentation;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Pane;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.service.RestaurantService;

import java.io.IOException;
import java.net.URL;
import java.util.List;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;

public class CustomerDashboardController implements Initializable {

    private static final Logger LOGGER = Logger.getLogger(CustomerDashboardController.class.getName());

    @FXML private Label welcomeLabel;
    @FXML private Button locationButton;
    @FXML private TextField searchField;

    @FXML private Pane restaurantCard1;
    @FXML private Label restaurantName1;
    @FXML private Label statusBadge1;

    @FXML private Pane restaurantCard2;
    @FXML private Label restaurantName2;
    @FXML private Label statusBadge2;

    @FXML private Pane restaurantCard3;
    @FXML private Label restaurantName3;
    @FXML private Label statusBadge3;

    @FXML private Pane restaurantCard4;
    @FXML private Label restaurantName4;
    @FXML private Label statusBadge4;

    private RestaurantService restaurantService;
    private User currentUser;


    private List<Restaurant> currentOpenRestaurants;

    public void setCurrentUser(User user) {
        this.currentUser = user;

        if (user == null) {
            welcomeLabel.setText("Welcome back!");
            locationButton.setText("Your Location");
            return;
        }

        String name = user.getFullName();

        if (name == null || name.isBlank()) {
            name = user.getUsername();
        }

        welcomeLabel.setText("Welcome back, " + name + "!");

        String address = user.getAddress();

        if (address != null && !address.isBlank()) {
            locationButton.setText("📍 " + address);
        } else {
            locationButton.setText("Your Location");
        }
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        this.restaurantService = new RestaurantService(new RestaurantRepository());

        loadOpenRestaurants();
    }

    private void loadOpenRestaurants() {
        try {
            this.currentOpenRestaurants = restaurantService.getOpenRestaurants();

            Pane[] cards = {restaurantCard1, restaurantCard2, restaurantCard3, restaurantCard4};
            Label[] nameLabels = {restaurantName1, restaurantName2, restaurantName3, restaurantName4};
            Label[] badges = {statusBadge1, statusBadge2, statusBadge3, statusBadge4};

            for (int i = 0; i < cards.length; i++) {
                if (currentOpenRestaurants != null && i < currentOpenRestaurants.size()) {
                    Restaurant r = currentOpenRestaurants.get(i);
                    cards[i].setVisible(true);
                    cards[i].setManaged(true);
                    nameLabels[i].setText(r.getName());
                    badges[i].setText("Open");
                } else {
                    cards[i].setVisible(false);
                    cards[i].setManaged(false);
                }
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Error loading restaurants: {0}", e.getMessage());
        }
    }

    @FXML
    public void handleSearch(ActionEvent event) {
        String query = searchField.getText() != null ? searchField.getText().trim().toLowerCase() : "";
        if (query.isEmpty()) {
            loadOpenRestaurants();
            return;
        }

        filterCard(restaurantCard1, restaurantName1, query);
        filterCard(restaurantCard2, restaurantName2, query);
        filterCard(restaurantCard3, restaurantName3, query);
        filterCard(restaurantCard4, restaurantName4, query);
    }

    private void filterCard(Pane card, Label nameLabel, String query) {
        if (card != null && nameLabel != null) {
            boolean matches = nameLabel.getText().toLowerCase().contains(query);
            card.setVisible(matches);
            card.setManaged(matches);
        }
    }

    @FXML
    public void filterByCategory(ActionEvent event) {
        if (event.getSource() instanceof ToggleButton btn) {
            String category = btn.getText();
            if ("All".equalsIgnoreCase(category)) {
                loadOpenRestaurants();
            } else {
                handleSearch(event);
            }
        }
    }


    @FXML
    public void handleOpenMenu(ActionEvent event) {
        LOGGER.info("Opening Restaurant Menu...");

        if (currentOpenRestaurants == null || currentOpenRestaurants.isEmpty()) {
            return;
        }

        int selectedIndex = getCardIndexFromSource((Node) event.getSource());

        if (selectedIndex >= 0 && selectedIndex < currentOpenRestaurants.size()) {
            Restaurant selectedRestaurant = currentOpenRestaurants.get(selectedIndex);
            openMenuDialog(selectedRestaurant);
        } else {
            openMenuDialog(currentOpenRestaurants.get(0));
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
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/org/example/fooddelivery/RestaurantMenuDialog.fxml"));
            Parent root = loader.load();

            MenuController controller = loader.getController();
            controller.initData(restaurant, currentUser);

            Stage stage = new Stage();
            stage.setTitle(restaurant.getName() + " - Bringo Menu");
            stage.setScene(new Scene(root));
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.show();

        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to load RestaurantMenuDialog.fxml", e);
        }
    }

    @FXML
    public void handleLogout(ActionEvent event) {
        try {
            URL loginUrl = getClass().getResource("/org/example/fooddelivery/log.fxml");
            if (loginUrl == null) {
                loginUrl = getClass().getResource("/org/example/fooddelivery/login.fxml");
            }

            if (loginUrl != null) {
                Parent root = FXMLLoader.load(loginUrl);
                Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
                stage.setTitle("Login");
                stage.setScene(new Scene(root, 900, 550));
                setCurrentUser(null);
                stage.show();
            }
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to logout", e);
        }
    }
}