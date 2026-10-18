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

        if (selectedLatitude == null || selectedLongitude == null) {
            showMessage("Please select your delivery location on the map.", false);
            return;
        }

        try {
            User newUser = new User(email, password, Role.Customer, fullName, phone, selectedLatitude, selectedLongitude);
            newUser.setAddress(selectedAddress);

            userRepository.addUser(newUser);

            showMessage("Account created successfully! Redirecting...", true);

            goToLogin(event);

        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Error registering user: {0}", e.getMessage());
            showMessage(e.getMessage() != null ? e.getMessage() : "Registration failed.", false);
        }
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
            stage.setResizable(false);
            stage.setScene(new Scene(root, 650, 520));

            dialogController.setDialogStage(stage);
            stage.showAndWait();

            if (dialogController.isConfirmed()) {
                this.selectedLatitude = dialogController.getLatitude();
                this.selectedLongitude = dialogController.getLongitude();

                this.selectedAddress = GeocodingService.getAddressFromCoordinates(selectedLatitude, selectedLongitude);
                locationButton.setText("✓ " + selectedAddress);
                locationButton.setStyle("-fx-background-color: #E8F5E9; -fx-background-radius: 10; -fx-border-color: #2E7D32; -fx-border-radius: 10; -fx-border-width: 1.2; -fx-text-fill: #1B5E20; -fx-font-size: 13px; -fx-font-weight: bold; -fx-cursor: hand;");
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
            Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
            stage.setTitle("Login");
            stage.setScene(new Scene(loginRoot, 900, 550));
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