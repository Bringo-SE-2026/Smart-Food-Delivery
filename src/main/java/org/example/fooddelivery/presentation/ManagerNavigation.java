package org.example.fooddelivery.presentation;

import javafx.fxml.FXMLLoader;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.stage.Stage;

import org.example.fooddelivery.domain.User;

import java.io.IOException;
import java.net.URL;

public final class ManagerNavigation {
    public static final String SESSION = ManagerNavigation.class.getName() + ".session";
    public static final String CONTROLLER = ManagerNavigation.class.getName() + ".controller";

    private ManagerNavigation() {}

    public static ManagerPageController dashboard(Node source, User user) throws IOException {
        Stage stage = (Stage) source.getScene().getWindow();
        ManagerSession old = (ManagerSession) stage.getProperties().get(SESSION);
        ManagerSession session =
                old != null && !old.isClosed() && old.user() == user
                        ? old
                        : new ManagerSession(user);
        return open(source, "manager_dashboard.fxml", session);
    }

    public static void openOrder(Node source, ManagerSession session, int orderId)
            throws IOException {
        ManagerPageController controller = open(source, "ManagerOrders.fxml", session);
        if (!(controller instanceof OrderSelectionTarget target))
            throw new IOException("Invalid orders screen");
        target.selectOrder(orderId);
    }

    public static ManagerPageController open(Node source, String file, ManagerSession session)
            throws IOException {
        if (session == null || session.isClosed()) throw new IOException("Please sign in again.");
        Stage stage = (Stage) source.getScene().getWindow();
        ManagerPageController previous =
                (ManagerPageController) stage.getProperties().get(CONTROLLER);
        if (previous != null && previous.isMutating())
            throw new IOException("Please wait for the current action.");
        FXMLLoader loader = new FXMLLoader(resource(file));
        Parent root = loader.load();
        if (!(loader.getController() instanceof ManagerPageController controller))
            throw new IOException("Invalid manager screen");
        controller.setActivePage(file);
        controller.setSession(session);
        if (previous != null) previous.dispose();
        ManagerSession old = (ManagerSession) stage.getProperties().put(SESSION, session);
        if (old != null && old != session) old.close();
        stage.getProperties().put(CONTROLLER, controller);
        String title =
                switch (file) {
                    case "manager_dashboard.fxml" -> "BRINGO - Dashboard";
                    case "ManagerOrders.fxml" -> "BRINGO - Orders & Dispatch";
                    case "ManagerRestaurants.fxml" -> "BRINGO - Restaurants & Menu";
                    case "ManagerDrivers.fxml" -> "BRINGO - Drivers Fleet";
                    case "ManagerProfile.fxml" -> "BRINGO - Profile";
                    default -> "BRINGO";
                };
        stage.setTitle(title);
        double width = stage.getScene() == null ? 1050 : Math.max(860, stage.getScene().getWidth());
        double height =
                stage.getScene() == null ? 680 : Math.max(550, stage.getScene().getHeight());
        stage.setMinWidth(860);
        stage.setMinHeight(570);
        stage.setResizable(true);
        stage.setScene(new Scene(root, width, height));
        stage.setOnHidden(
                e -> {
                    ManagerPageController current =
                            (ManagerPageController) stage.getProperties().get(CONTROLLER);
                    if (current != null) current.dispose();
                    ManagerSession currentSession =
                            (ManagerSession) stage.getProperties().get(SESSION);
                    if (currentSession != null) currentSession.close();
                });
        stage.show();
        return controller;
    }

    public static void logout(Node source) throws IOException {
        Stage stage = (Stage) source.getScene().getWindow();
        ManagerPageController old = (ManagerPageController) stage.getProperties().get(CONTROLLER);
        if (old != null && old.isMutating())
            throw new IOException("Please wait for the current action.");
        Parent root = new FXMLLoader(resource("log.fxml")).load();
        if (old != null) old.dispose();
        ManagerSession session = (ManagerSession) stage.getProperties().remove(SESSION);
        if (session != null) session.close();
        stage.getProperties().remove(CONTROLLER);
        double width = stage.getScene() == null ? 1050 : Math.max(860, stage.getScene().getWidth());
        double height =
                stage.getScene() == null ? 680 : Math.max(550, stage.getScene().getHeight());
        stage.setTitle("BRINGO - Sign In");
        stage.setMinWidth(860);
        stage.setMinHeight(550);
        stage.setResizable(true);
        stage.setScene(new Scene(root, width, height));
        stage.show();
    }

    public static URL resource(String file) throws IOException {
        URL url = ManagerNavigation.class.getResource("/org/example/fooddelivery/" + file);
        if (url == null) throw new IOException("Screen not found: " + file);
        return url;
    }

    public static void showError(Node source, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message);
        if (source.getScene() != null) alert.initOwner(source.getScene().getWindow());
        alert.setHeaderText("Unable to open this screen");
        alert.setTitle("BRINGO");
        alert.showAndWait();
    }
}
