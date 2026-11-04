package org.example.fooddelivery.presentation;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.service.AuthService;

import java.io.IOException;
import java.net.URL;
import java.util.ResourceBundle;
import java.util.logging.Level;
import java.util.logging.Logger;

public class LoginController implements Initializable {

    private static final Logger LOGGER = Logger.getLogger(LoginController.class.getName());

    @FXML private TextField usernameField;
    @FXML private PasswordField hiddenPasswordField;
    @FXML private TextField visiblePasswordField;
    @FXML private SVGPath eyeIcon;
    @FXML private Label errorLabel;

    private AuthService authService;

    @Override
    public void initialize(URL url, ResourceBundle resourceBundle) {
        visiblePasswordField.textProperty().bindBidirectional(hiddenPasswordField.textProperty());

        this.authService = new AuthService(new UserRepository());

        if (errorLabel != null) {
            if (usernameField != null) {
                usernameField.textProperty().addListener((obs, oldV, newV) -> errorLabel.setText(""));
            }
            hiddenPasswordField.textProperty().addListener((obs, oldV, newV) -> errorLabel.setText(""));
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
    public void handleSignIn(ActionEvent event) {
        String username = (usernameField != null && usernameField.getText() != null)
                ? usernameField.getText().trim()
                : "";
        String password = hiddenPasswordField.getText() != null ? hiddenPasswordField.getText() : "";

        if (username.isEmpty() || password.isEmpty()) {
            showError("Please enter both username and password.");
            return;
        }

        try {
            User loggedInUser = authService.login(username, password);

            if (loggedInUser != null) {
                if (errorLabel != null) {
                    errorLabel.setText("");
                }
                navigateToNextScreen(event, loggedInUser);
            } else {
                showError("Invalid username or password.");
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Login failed for user: {0}", username);
            showError(UserErrorMessages.message(e, UserErrorMessages.Operation.SIGN_IN));
        }
    }


    private void navigateToNextScreen(ActionEvent event, User user) {
        String fxmlPath;
        String title;

        if (user.getRole() != null && user.getRole().name().equalsIgnoreCase("CUSTOMER")) {
            fxmlPath = "/org/example/fooddelivery/BringoHome.fxml";
            title = "Bringo - Home";
        } else {
            fxmlPath = "/org/example/fooddelivery/manager_dashboard.fxml";
            title = "Food Delivery - Manager";
        }

        URL screenUrl = getClass().getResource(fxmlPath);
        if (screenUrl != null) {
            try {
                FXMLLoader loader = new FXMLLoader(screenUrl);
                Parent root = loader.load();

                if (loader.getController() instanceof CustomerDashboardController controller) {
                    controller.setCurrentUser(user);
                }
                Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
                stage.setTitle(title);
                stage.setScene(new Scene(root, 900, 550));
                stage.show();
            } catch (IOException e) {
                LOGGER.log(Level.SEVERE, "Failed to load dashboard screen: " + fxmlPath, e);
                showError("Failed to load dashboard.");
            }
        } else {
            LOGGER.log(Level.INFO, "Login successful for {0}. Next screen ({1}) not created yet.",
                    new Object[]{user.getUsername(), fxmlPath});
        }
    }

    @FXML
    public void goToSignUp(ActionEvent event) {
        URL signUpUrl = getClass().getResource("/org/example/fooddelivery/Sign up soft.fxml");
        if (signUpUrl == null) {
            LOGGER.log(Level.WARNING, "Sign up FXML file not found at /org/example/fooddelivery/Sign up soft.fxml");
            showError("Sign Up screen is not available.");
            return;
        }

        try {
            Parent root = FXMLLoader.load(signUpUrl);
            Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
            stage.setTitle("Sign up");
            stage.setScene(new Scene(root, 900, 550));
            stage.show();
        } catch (IOException e) {
            LOGGER.log(Level.SEVERE, "Failed to open Sign Up screen", e);
            showError("Could not open sign up page.");
        }
    }

    private void showError(String message) {
        if (errorLabel != null) {
            errorLabel.setText(message);
        } else {
            LOGGER.log(Level.WARNING, "Login error: {0}", message);
        }
    }

    public void setAuthService(AuthService authService) {
        this.authService = authService;
    }
}