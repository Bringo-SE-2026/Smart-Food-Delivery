package org.example.fooddelivery.presentation;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.util.ResourceBundle;

public class LoginController implements Initializable {

    @FXML private PasswordField hiddenPasswordField;
    @FXML private TextField visiblePasswordField;
    @FXML private SVGPath eyeIcon;

    @Override
    public void initialize(URL url, ResourceBundle resourceBundle) {

        visiblePasswordField.textProperty().bindBidirectional(hiddenPasswordField.textProperty());
    }


    @FXML
    public void togglePasswordVisibility() {
        boolean isHidden = hiddenPasswordField.isVisible();
        hiddenPasswordField.setVisible(!isHidden);
        visiblePasswordField.setVisible(isHidden);

        if (isHidden) {
            visiblePasswordField.requestFocus();
            visiblePasswordField.positionCaret(visiblePasswordField.getText().length());
        } else {
            hiddenPasswordField.requestFocus();
            hiddenPasswordField.positionCaret(hiddenPasswordField.getText().length());
        }
    }


    @FXML
    public void goToSignUp(ActionEvent event) {
        try {
            Parent root = FXMLLoader.load(getClass().getResource("/org/example/fooddelivery/Sign up soft.fxml"));
            Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
            stage.setTitle("Sign up");
            stage.setScene(new Scene(root, 900, 550));
            stage.show();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}