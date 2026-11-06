package org.example.fooddelivery.presentation;

import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.User;


import java.io.IOException;
import java.net.URL;

public final class CustomerNavigation {
    private static final String VIEWS = "/org/example/fooddelivery/";
    private static final String CONTROLLER = CustomerNavigation.class.getName() + ".controller";

    private CustomerNavigation() { }

    public static void home(Node source, User user) throws IOException {
        open(source, "BringoHome.fxml", CustomerSession.forUser(user));
    }

    public static void restaurants(Node source, User user) throws IOException {
        open(source, "Restaurants.fxml", CustomerSession.forUser(user));
    }

    public static void profile(Node source, User user) throws IOException {
        open(source, "Profile.fxml", CustomerSession.forUser(user));
    }

    public static void myOrders(Node source, User user) throws IOException {
        open(source, "MyOrders.fxml", CustomerSession.forUser(user));
    }

    public static void cart(Node source, User user) throws IOException {
        open(source, "Cart.fxml", CustomerSession.forUser(user));
    }

    public static void logout(Node source) throws IOException {
        Stage stage = (Stage) source.getScene().getWindow();
        Object prev = stage.getProperties().remove(CONTROLLER);
        if (prev instanceof CustomerPageController old) {
            old.dispose();
            old.session.close();
        }
        CustomerSession.closeActive();
        Parent root = new FXMLLoader(resource("log.fxml")).load();
        double width = stage.getScene() == null ? 900 : Math.max(820, stage.getScene().getWidth());
        double height = stage.getScene() == null ? 550 : Math.max(500, stage.getScene().getHeight());
        stage.setTitle("BRINGO - Sign In");
        stage.setMinWidth(820);
        stage.setMinHeight(500);
        stage.setResizable(true);
        stage.setScene(new Scene(root, width, height));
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
        dialog.setMinWidth(640);
        dialog.setMinHeight(440);
        dialog.setResizable(true);
        dialog.setScene(new Scene(root, 720, 480));
        dialog.showAndWait();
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
        alert.setTitle("BRINGO");
        alert.setHeaderText("Unable to open this screen");
        alert.setContentText(message);
        alert.showAndWait();
    }

    public static CustomerPageController open(Node source, String file, CustomerSession session) throws IOException {
        if (session == null || session.user() == null) {
            throw new IOException("Your session is unavailable. Please sign in again.");
        }
        String title = switch (file) {
            case "BringoHome.fxml" -> "BRINGO - Home";
            case "Restaurants.fxml" -> "BRINGO - Restaurants";
            case "MyOrders.fxml" -> "BRINGO - My Orders";
            case "Notifications.fxml" -> "BRINGO - Notifications";
            case "Cart.fxml" -> "BRINGO - Cart";
            case "Profile.fxml" -> "BRINGO - My Profile";
            default -> "BRINGO";
        };
        Stage stage = (Stage) source.getScene().getWindow();
        Object prev = stage.getProperties().get(CONTROLLER);
        if (prev instanceof CustomerPageController old && old.isMutating()) {
            throw new IOException("Please wait for the current action.");
        }
        FXMLLoader loader = new FXMLLoader(resource(file));
        Parent root = loader.load();
        Object ctrl = loader.getController();
        if (ctrl instanceof CustomerPageController pageController) {
            pageController.setActivePage(file);
            pageController.setSession(session);
            if (prev instanceof CustomerPageController old) {
                old.dispose();
            }
            stage.getProperties().put(CONTROLLER, pageController);
            if (stage.getProperties().putIfAbsent(CONTROLLER + ".cleanup", true) == null) {
                stage.addEventHandler(WindowEvent.WINDOW_HIDDEN, event -> {
                    Object current = stage.getProperties().remove(CONTROLLER);
                    if (current instanceof CustomerPageController page) {
                        page.dispose();
                        page.session.close();
                    }
                });
            }
        } else if (ctrl instanceof UserAwareController controller) {
            controller.setCurrentUser(session.user());
        }
        double width = stage.getScene() == null ? 900 : Math.max(820, stage.getScene().getWidth());
        double height = stage.getScene() == null ? 550 : Math.max(500, stage.getScene().getHeight());
        stage.setTitle(title);
        stage.setMinWidth(820);
        stage.setMinHeight(500);
        stage.setResizable(true);
        stage.setScene(new Scene(root, width, height));
        stage.show();
        return ctrl instanceof CustomerPageController cpc ? cpc : null;
    }
}
