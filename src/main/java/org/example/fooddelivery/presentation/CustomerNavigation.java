package org.example.fooddelivery.presentation;

import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;

import java.io.IOException;
import java.net.URL;


public final class CustomerNavigation {
    private static final String VIEWS = "/org/example/fooddelivery/";
    private CustomerNavigation() { }

    public static void home(Node source, User user) throws IOException {
        open(source, "BringoHome.fxml", "Bringo - Home", user);
    }
    public static void restaurants(Node source, User user) throws IOException {
        open(source, "Restaurants.fxml", "Bringo - Restaurants", user);
    }
    public static void profile(Node source, User user) throws IOException {
        open(source, "Profile.fxml", "Bringo - My Profile", user);
    }
    private static void open(Node source, String file, String title, User user) throws IOException {
        if (user == null) throw new IOException("Your session is unavailable. Please sign in again.");
        FXMLLoader loader = new FXMLLoader(resource(file));
        Parent root = loader.load();
        if (!(loader.getController() instanceof UserAwareController controller)) {
            throw new IOException("The screen cannot receive your account information.");
        }
        controller.setCurrentUser(user);
        Stage stage = (Stage) source.getScene().getWindow();
        stage.setTitle(title);
        stage.setScene(new Scene(root, 900, 550));
        stage.show();
    }
    public static void logout(Node source) throws IOException {
        Parent root = new FXMLLoader(resource("log.fxml")).load();
        Stage stage = (Stage) source.getScene().getWindow();
        stage.setTitle("Bringo - Sign In");
        stage.setScene(new Scene(root, 900, 550));
        stage.show();
    }
    public static void menu(Node source, Restaurant restaurant, User user) throws IOException {
        if (user == null) throw new IOException("Please sign in before placing an order.");
        FXMLLoader loader = new FXMLLoader(resource("RestaurantMenuDialog.fxml"));
        Parent root = loader.load();
        MenuController controller = loader.getController();
        controller.initData(restaurant, user);
        Stage dialog = new Stage();
        dialog.initOwner(source.getScene().getWindow());
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle(restaurant.getName() + " - Bringo Menu");
        dialog.setResizable(false);
        dialog.setScene(new Scene(root));
        dialog.show();
    }
    public static URL resource(String file) throws IOException {
        URL url = CustomerNavigation.class.getResource(VIEWS + file);
        if (url == null) throw new IOException("Screen not found: " + file);
        return url;
    }
    public static void showError(Node source, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        if (source.getScene() != null && source.getScene().getWindow() != null) {
            alert.initOwner(source.getScene().getWindow());
        }
        alert.setTitle("Bringo");
        alert.setHeaderText("Unable to open this screen");
        alert.setContentText(message);
        alert.showAndWait();
    }
}
