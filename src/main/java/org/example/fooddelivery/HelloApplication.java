package org.example.fooddelivery;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.example.fooddelivery.service.NotificationDispatcher;

import org.example.fooddelivery.persistence.DatabaseConnection;
import org.example.fooddelivery.persistence.NotificationRepository;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.persistence.OrderRepository;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.presentation.CustomerSession;

import java.io.IOException;

public class HelloApplication extends Application {
    private NotificationDispatcher notificationWorker;
    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader fxmlLoader = new FXMLLoader(HelloApplication.class.getResource("/org/example/fooddelivery/log.fxml"));
        Scene scene = new Scene(fxmlLoader.load(), 900, 550);
        stage.setTitle("BRINGO - Sign In");
        stage.setMinWidth(820);
        stage.setMinHeight(500);
        stage.setResizable(true);
        stage.setScene(scene);
        stage.setOnCloseRequest(event -> {
            stopNotificationWorker();
            clearTemporaryStorageIfInMemory();
        });
        stage.show();
        notificationWorker = NotificationDispatcher.startApplicationWorker();
    }

    @Override
    public void stop() {
        stopNotificationWorker();
        CustomerSession.closeActive();
        clearTemporaryStorageIfInMemory();
    }

    private void stopNotificationWorker() {
        if (notificationWorker != null) notificationWorker.close();
    }

    private static void clearTemporaryStorageIfInMemory() {
        if (!DatabaseConnection.isConfigured()) {
            UserRepository.clearOnClose();
            RestaurantRepository.clearOnClose();
            DriverRepository.clearOnClose();
            OrderRepository.clearOnClose();
            NotificationRepository.resetSharedStorage();
        }
    }

    public static void main(String[] args) {
        launch();
    }
}