package org.example.fooddelivery.presentation;

import javafx.event.ActionEvent;
import javafx.application.Platform;
import javafx.concurrent.Task;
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
    private boolean authenticating;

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
        if (authenticating) {
            return;
        }
        String username = (usernameField != null && usernameField.getText() != null)
                ? usernameField.getText().trim()
                : "";
        String password = hiddenPasswordField.getText() != null ? hiddenPasswordField.getText() : "";

        if (username.isEmpty() || password.isEmpty()) {
            showError("Please enter both username and password.");
            return;
        }

        Node source = event != null && event.getSource() instanceof Node n ? n : usernameField;
        if (!Platform.isFxApplicationThread()) {
            try {
                User loggedInUser = authService.login(username, password);
                if (loggedInUser != null) {
                    if (errorLabel != null) {
                        errorLabel.setText("");
                    }
                    navigateToNextScreen(source, loggedInUser);
                } else {
                    showError("Invalid username or password.");
                }
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, "Login failed for user: {0}", username);
                showError(UserErrorMessages.message(e, UserErrorMessages.Operation.SIGN_IN));
            }
            return;
        }

        authenticating = true;
        if (source != null) {
            source.setDisable(true);
        }
        Task<User> loginTask = new Task<>() {
            @Override
            protected User call() {
                return authService.login(username, password);
            }
        };
        loginTask.setOnSucceeded(ev -> {
            authenticating = false;
            if (source != null) {
                source.setDisable(false);
            }
            User loggedInUser = loginTask.getValue();
            if (loggedInUser != null) {
                if (errorLabel != null) {
                    errorLabel.setText("");
                }
                navigateToNextScreen(source, loggedInUser);
            } else {
                showError("Invalid username or password.");
            }
        });
        loginTask.setOnFailed(ev -> {
            authenticating = false;
            if (source != null) {
                source.setDisable(false);
            }
            Throwable e = loginTask.getException();
            LOGGER.log(Level.WARNING, "Login failed for user: {0}", username);
            showError(UserErrorMessages.message(e, UserErrorMessages.Operation.SIGN_IN));
        });
        Thread thread = new Thread(loginTask, "bringo-auth-login");
        thread.setDaemon(true);
        thread.start();
    }


    private void navigateToNextScreen(Node source, User user) {
        Node targetNode = (source != null && source.getScene() != null)
                ? source
                : (usernameField != null && usernameField.getScene() != null ? usernameField : errorLabel);
        if (targetNode == null || targetNode.getScene() == null) {
            return;
        }
        boolean isManager = user.getRole() == org.example.fooddelivery.domain.Role.Manger;
        if (!isManager) {
            if (user.getRole() == null) {
                user.setRole(org.example.fooddelivery.domain.Role.Customer);
            }
            try {
                CustomerNavigation.home(targetNode, user);
            } catch (Throwable e) {
                LOGGER.log(Level.SEVERE, "Failed to load customer home", e);
                showError("Failed to load dashboard.");
            }
        } else {
            try {
                ManagerNavigation.dashboard(targetNode, user);
            } catch (Throwable e) {
                LOGGER.log(Level.SEVERE, "Failed to load manager dashboard", e);
                showError("Failed to load dashboard.");
            }
        }
    }

    @FXML
    public void goToSignUp(ActionEvent event) {
        URL signUpUrl = getClass().getResource("/org/example/fooddelivery/Sign up soft.fxml");
        if (signUpUrl == null) {
            LOGGER.log(Level.WARNING, "Sign up FXML file not found");
            showError("Sign Up screen is not available.");
            return;
        }

        try {
            Parent root = FXMLLoader.load(signUpUrl);
            Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
            double width = stage.getScene() == null ? 900 : Math.max(820, stage.getScene().getWidth());
            double height = stage.getScene() == null ? 550 : Math.max(540, stage.getScene().getHeight());
            stage.setTitle("BRINGO - Sign Up");
            stage.setMinWidth(820);
            stage.setMinHeight(540);
            stage.setResizable(true);
            stage.setScene(new Scene(root, width, height));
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