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
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.shape.SVGPath;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.service.GeocodingService;

import javafx.application.Platform;
import javafx.concurrent.Task;
import org.example.fooddelivery.service.AuthService;
import java.util.Locale;

import java.io.IOException;
import java.net.URL;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;

public class HelloController implements Initializable {

    private static final Logger LOGGER = Logger.getLogger(HelloController.class.getName());

    @FXML private TextField fullNameField;
    @FXML private TextField emailField;
    @FXML private TextField phoneField;

    @FXML private PasswordField hiddenPasswordField;
    @FXML private TextField visiblePasswordField;
    @FXML private SVGPath eyeIcon;

    @FXML private PasswordField hiddenConfirmPasswordField;
    @FXML private TextField visibleConfirmPasswordField;
    @FXML private SVGPath eyeIcon2;

    @FXML private Button locationButton;
    @FXML private Label messageLabel;

    private Double selectedLatitude = null;
    private Double selectedLongitude = null;
    private String selectedAddress = "";

    private UserRepository userRepository;
    private boolean registering;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        this.userRepository = new UserRepository();

        visiblePasswordField.textProperty().bindBidirectional(hiddenPasswordField.textProperty());
        visibleConfirmPasswordField.textProperty().bindBidirectional(hiddenConfirmPasswordField.textProperty());

        if (fullNameField != null) {
            fullNameField.textProperty().addListener((obs, oldV, newV) -> clearMessage());
        }
        if (emailField != null) {
            emailField.textProperty().addListener((obs, oldV, newV) -> clearMessage());
        }
        if (phoneField != null) {
            phoneField.textProperty().addListener((obs, oldV, newV) -> clearMessage());
        }
    }

    @FXML
    public void handleSignUp(ActionEvent event) {
        if (registering) {
            return;
        }
        String fullName = fullNameField != null && fullNameField.getText() != null ? fullNameField.getText().trim() : "";
        String email = emailField != null && emailField.getText() != null ? emailField.getText().trim() : "";
        String phone = phoneField != null && phoneField.getText() != null ? phoneField.getText().trim() : "";
        String password = hiddenPasswordField.getText() != null ? hiddenPasswordField.getText() : "";
        String confirmPassword = hiddenConfirmPasswordField.getText() != null ? hiddenConfirmPasswordField.getText() : "";

        if (fullName.isEmpty() || email.isEmpty() || phone.isEmpty() || password.isEmpty()) {
            showMessage("Please fill in all required fields.", false);
            return;
        }

        if (!password.equals(confirmPassword)) {
            showMessage("Passwords do not match!", false);
            return;
        }

        double lat = selectedLatitude != null ? selectedLatitude : 32.2211;
        double lon = selectedLongitude != null ? selectedLongitude : 35.2544;
        String address = (selectedAddress != null && !selectedAddress.isBlank()) ? selectedAddress : "Nablus";

        final User newUser;
        try {
            newUser = new User(email, password, Role.Customer, fullName, phone, lat, lon);
            newUser.setAddress(address);
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "User registration validation failed.");
            showMessage(UserErrorMessages.message(e, UserErrorMessages.Operation.REGISTER), false);
            return;
        }

        Node source = event != null && event.getSource() instanceof Node n ? n : emailField;
        if (!Platform.isFxApplicationThread()) {
            try {
                new AuthService(userRepository).register(newUser);
                showMessage("Account created successfully! Redirecting...", true);
                goToLogin(event);
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "User registration failed.");
                showMessage(UserErrorMessages.message(e, UserErrorMessages.Operation.REGISTER), false);
            }
            return;
        }

        registering = true;
        if (source != null) {
            source.setDisable(true);
        }
        Task<User> registerTask = new Task<>() {
            @Override
            protected User call() {
                if (selectedLatitude != null
                        && selectedLongitude != null
                        && (newUser.getAddress() == null
                        || newUser.getAddress().isBlank()
                        || newUser.getAddress().startsWith("Location ("))) {
                    String resolved = GeocodingService.getAddressFromCoordinates(selectedLatitude, selectedLongitude);
                    if (resolved != null && !resolved.isBlank()) {
                        newUser.setAddress(resolved);
                    }
                }
                return new AuthService(userRepository).register(newUser);
            }
        };
        registerTask.setOnSucceeded(ev -> {
            registering = false;
            if (source != null) {
                source.setDisable(false);
            }
            showMessage("Account created successfully! Redirecting...", true);
            goToLogin(event);
        });
        registerTask.setOnFailed(ev -> {
            registering = false;
            if (source != null) {
                source.setDisable(false);
            }
            Throwable e = registerTask.getException();
            LOGGER.log(Level.WARNING, "User registration failed.");
            showMessage(UserErrorMessages.message(e, UserErrorMessages.Operation.REGISTER), false);
        });
        Thread thread = new Thread(registerTask, "bringo-auth-register");
        thread.setDaemon(true);
        thread.start();
    }

    @FXML
    public void openMapModal() {
        URL mapUrl = getClass().getResource("/org/example/fooddelivery/MapDialog.fxml");
        if (mapUrl == null) {
            LOGGER.log(Level.WARNING, "MapDialog.fxml not found!");
            showMessage("Map feature is currently unavailable.", false);
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(mapUrl);
            Parent root = loader.load();

            MapDialogController dialogController = loader.getController();

            Stage stage = new Stage();
            stage.setTitle("Select Delivery Location");
            stage.initModality(Modality.APPLICATION_MODAL);
            stage.setMinWidth(520);
            stage.setMinHeight(420);
            stage.setResizable(true);
            stage.setScene(new Scene(root, 650, 520));

            dialogController.setDialogStage(stage);
            stage.showAndWait();

            if (dialogController.isConfirmed()) {
                final double lat = dialogController.getLatitude();
                final double lon = dialogController.getLongitude();
                this.selectedLatitude = lat;
                this.selectedLongitude = lon;
                this.selectedAddress = String.format(Locale.US, "Location (%.3f, %.3f)", lat, lon);
                locationButton.setText("Selected: " + selectedAddress);
                locationButton.setStyle("-fx-background-color: #E8F5E9; -fx-background-radius: 10; -fx-border-color: #2E7D32; -fx-border-radius: 10; -fx-border-width: 1.2; -fx-text-fill: #1B5E20; -fx-font-size: 13px; -fx-font-weight: bold; -fx-cursor: hand;");

                Task<String> geoTask = new Task<>() {
                    @Override
                    protected String call() {
                        return GeocodingService.getAddressFromCoordinates(lat, lon);
                    }
                };
                geoTask.setOnSucceeded(ev -> {
                    String resolved = geoTask.getValue();
                    if (resolved != null && !resolved.isBlank()) {
                        selectedAddress = resolved;
                        locationButton.setText("Selected: " + resolved);
                    }
                });
                Thread t = new Thread(geoTask, "bringo-signup-geocoding");
                t.setDaemon(true);
                t.start();
            }

        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to load MapDialog modal", e);
            showMessage("Could not open the map dialog.", false);
        }
    }

    @FXML
    public void togglePasswordVisibility() {
        boolean isHidden = hiddenPasswordField.isVisible();
        hiddenPasswordField.setVisible(!isHidden);
        visiblePasswordField.setVisible(isHidden);

        if (eyeIcon != null) {
            eyeIcon.setOpacity(isHidden ? 0.6 : 1.0);
        }

        if (isHidden) {
            visiblePasswordField.requestFocus();
            visiblePasswordField.positionCaret(visiblePasswordField.getText().length());
        } else {
            hiddenPasswordField.requestFocus();
            hiddenPasswordField.positionCaret(hiddenPasswordField.getText().length());
        }
    }

    @FXML
    public void toggleConfirmPasswordVisibility() {
        boolean isHidden = hiddenConfirmPasswordField.isVisible();
        hiddenConfirmPasswordField.setVisible(!isHidden);
        visibleConfirmPasswordField.setVisible(isHidden);

        if (eyeIcon2 != null) {
            eyeIcon2.setOpacity(isHidden ? 0.6 : 1.0);
        }

        if (isHidden) {
            visibleConfirmPasswordField.requestFocus();
            visibleConfirmPasswordField.positionCaret(visibleConfirmPasswordField.getText().length());
        } else {
            hiddenConfirmPasswordField.requestFocus();
            hiddenConfirmPasswordField.positionCaret(hiddenConfirmPasswordField.getText().length());
        }
    }

    @FXML
    public void goToLogin(ActionEvent event) {
        URL loginUrl = getClass().getResource("/org/example/fooddelivery/log.fxml");
        if (loginUrl == null) {
            loginUrl = getClass().getResource("/org/example/fooddelivery/login.fxml");
        }

        if (loginUrl == null) {
            LOGGER.log(Level.WARNING, "Login FXML file could not be found!");
            showMessage("Could not find login screen.", false);
            return;
        }

        try {
            Parent loginRoot = FXMLLoader.load(loginUrl);
            Node sourceNode = (event != null
                    && event.getSource() instanceof Node n
                    && n.getScene() != null)
                    ? n
                    : (emailField != null && emailField.getScene() != null
                    ? emailField : fullNameField);

            if (sourceNode == null || sourceNode.getScene() == null) {
                return;
            }

            Stage stage = (Stage) sourceNode.getScene().getWindow();
            double width = stage.getScene() == null
                    ? 900 : Math.max(820, stage.getScene().getWidth());
            double height = stage.getScene() == null
                    ? 550 : Math.max(500, stage.getScene().getHeight());

            stage.setTitle("BRINGO - Sign In");
            stage.setMinWidth(820);
            stage.setMinHeight(500);
            stage.setResizable(true);
            stage.setScene(new Scene(loginRoot, width, height));
            stage.show();
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to navigate to login screen", e);
            showMessage("Could not load login screen.", false);
        }
    }

    private void showMessage(String text, boolean isSuccess) {
        if (messageLabel != null) {
            messageLabel.setStyle(isSuccess ? "-fx-text-fill: #2E7D32;" : "-fx-text-fill: #D32F2F;");
            messageLabel.setText(text);
        }
    }

    private void clearMessage() {
        if (messageLabel != null) {
            messageLabel.setText("");
        }
    }
}