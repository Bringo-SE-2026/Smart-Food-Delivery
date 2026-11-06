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
import java.util.Locale;
import java.util.ResourceBundle;

public class MapDialogController implements Initializable {

    @FXML private WebView webView;
    @FXML private Button confirmButton;
    @FXML private Label statusLabel;
    @FXML private Label headingLabel;

    private Stage dialogStage;
    private Double latitude = null;
    private Double longitude = null;
    private boolean confirmed = false;
    private final JavaBridge bridge = new JavaBridge();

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

    public void configureRestaurantLocation(Double lat, Double lng) {
        if (headingLabel != null) headingLabel.setText("Select Restaurant Location");
        if (statusLabel != null) statusLabel.setText("Click the restaurant's location on the map, then confirm.");
        if (validCoordinates(lat, lng)) {
            latitude = lat;
            longitude = lng;
            if (confirmButton != null) confirmButton.setDisable(false);
            showSelectedLocation();
        }
    }

    private static boolean validCoordinates(Double lat, Double lng) {
        return lat != null && lng != null && Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180;
    }

    private void showSelectedLocation() {
        if (webView == null || !validCoordinates(latitude, longitude)
                || webView.getEngine().getLoadWorker().getState() != Worker.State.SUCCEEDED) return;
        try {
            webView.getEngine().executeScript(String.format(Locale.US,
                    "setSelectedLocation(%.10f, %.10f)", latitude, longitude));
        } catch (RuntimeException ex) {
            if (statusLabel != null) statusLabel.setText("Map unavailable. You can cancel and enter coordinates manually.");
        }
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
                    window.setMember("javaApp", bridge);
                    showSelectedLocation();
                } catch (Exception ignored) {
                }
            } else if (newState == Worker.State.FAILED && statusLabel != null) {
                statusLabel.setText("Could not load map tiles. Please check your network connection.");
            }
        });

        URL mapUrl = getClass().getResource("/org/example/fooddelivery/map.html");
        if (mapUrl == null) {
            mapUrl = getClass().getResource("/map.html");
        }

        if (mapUrl != null) {
            webEngine.load(mapUrl.toExternalForm());
        } else if (statusLabel != null) {
            statusLabel.setText("Map resource is unavailable.");
        }
    }

    @FXML
    public void handleConfirm() {
        if (!validCoordinates(latitude, longitude)) {
            if (statusLabel != null) statusLabel.setText("Select a valid location before confirming.");
            return;
        }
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
                if (!validCoordinates(lat, lng)) {
                    if (statusLabel != null) statusLabel.setText("That location is outside the valid coordinate range.");
                    return;
                }
                latitude = lat;
                longitude = lng;

                if (confirmButton != null) {
                    confirmButton.setDisable(false);
                }

                if (statusLabel != null) {
                    statusLabel.setText(String.format(Locale.US, "Location pinned: %.4f, %.4f", lat, lng));
                }
            });
        }
    }
}