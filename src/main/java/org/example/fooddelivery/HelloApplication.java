package org.example.fooddelivery;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.example.fooddelivery.service.NotificationDispatcher;

import java.io.IOException;

public class HelloApplication extends Application {
    private NotificationDispatcher notificationWorker;
    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader fxmlLoader = new FXMLLoader(HelloApplication.class.getResource("/org/example/fooddelivery/log.fxml"));
        Scene scene = new Scene(fxmlLoader.load(), 900, 550);
        stage.setTitle("Login");
        stage.setScene(scene);
        stage.show();
        notificationWorker = NotificationDispatcher.startApplicationWorker();
    }

    @Override
    public void stop() {
        if (notificationWorker != null) notificationWorker.close();
    }

    public static void main(String[] args) {
        launch();
    }
}