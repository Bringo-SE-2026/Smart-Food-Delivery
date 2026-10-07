package org.example.fooddelivery.presentation;

import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import netscape.javascript.JSObject;

import java.net.URL;
import java.util.ResourceBundle;

public class MapDialogController implements Initializable {

    @FXML private WebView webView;
    @FXML private Button confirmButton;
    @FXML private Label statusLabel;

    private Stage dialogStage;
    private Double latitude = null;
    private Double longitude = null;
    private boolean confirmed = false;

    public void setDialogStage(Stage dialogStage) {
        this.dialogStage = dialogStage;
    }

    public boolean isConfirmed() {
        return confirmed;
    }

    public Double getLatitude() {
        return latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        WebEngine webEngine = webView.getEngine();


        webEngine.setJavaScriptEnabled(true);
        webEngine.setUserAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");

        webEngine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
            if (newState == Worker.State.SUCCEEDED) {
                try {
                    JSObject window = (JSObject) webEngine.executeScript("window");
                    window.setMember("javaApp", new JavaBridge());
                    System.out.println(">>> Map loaded successfully and JavaScript bridge is connected!");
                } catch (Exception e) {
                    System.err.println("Error initializing JavaScript bridge: " + e.getMessage());
                }
            } else if (newState == Worker.State.FAILED) {
                System.err.println("Failed to load map HTML in WebView! Check internet or script links.");
            }
        });

        webEngine.setOnError(event -> System.err.println("WebView Error: " + event.getMessage()));


        URL mapUrl = getClass().getResource("/org/example/fooddelivery/map.html");

        if (mapUrl == null) {
            mapUrl = getClass().getResource("/org.example.fooddelivery/map.html");
        }
        if (mapUrl == null) {
            mapUrl = getClass().getResource("/map.html");
        }

        if (mapUrl != null) {
            System.out.println(">>> Found map.html at: " + mapUrl.toExternalForm());
            webEngine.load(mapUrl.toExternalForm());
        } else {
            System.err.println("CRITICAL ERROR: map.html not found! Please check the resources folder structure.");
        }
    }

    @FXML
    public void handleConfirm() {
        this.confirmed = true;
        if (dialogStage != null) {
            dialogStage.close();
        }
    }

    @FXML
    public void handleCancel() {
        this.confirmed = false;
        if (dialogStage != null) {
            dialogStage.close();
        }
    }

    public class JavaBridge {
        public void setLocation(double lat, double lng) {
            Platform.runLater(() -> {
                latitude = lat;
                longitude = lng;

                if (confirmButton != null) {
                    confirmButton.setDisable(false);
                }

                if (statusLabel != null) {
                    statusLabel.setText(String.format("Location pinned: %.4f, %.4f", lat, lng));
                }

                System.out.println(String.format(">>> [SUCCESS] Pin placed at: Latitude=%.5f, Longitude=%.5f", lat, lng));
            });
        }
    }
}