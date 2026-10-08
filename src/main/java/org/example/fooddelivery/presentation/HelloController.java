package org.example.fooddelivery.presentation;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseEvent;
import javafx.scene.shape.SVGPath;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.util.ResourceBundle;

public class HelloController implements Initializable {

    @FXML private PasswordField hiddenPasswordField;
    @FXML private TextField visiblePasswordField;
    @FXML private SVGPath eyeIcon;

    @FXML private PasswordField hiddenConfirmPasswordField;
    @FXML private TextField visibleConfirmPasswordField;
    @FXML private SVGPath eyeIcon2;

    @FXML private Button locationButton;

    private Double selectedLatitude = null;
    private Double selectedLongitude = null;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        visiblePasswordField.textProperty().bindBidirectional(hiddenPasswordField.textProperty());
        visibleConfirmPasswordField.textProperty().bindBidirectional(hiddenConfirmPasswordField.textProperty());
    }

    @FXML
    public void openMapModal() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/org/example/fooddelivery/MapDialog.fxml"));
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

                locationButton.setText(String.format("✓ Location Set (%.3f, %.3f)", selectedLatitude, selectedLongitude));
                locationButton.setStyle("-fx-background-color: #E8F5E9; -fx-background-radius: 10; -fx-border-color: #2E7D32; -fx-border-radius: 10; -fx-border-width: 1.2; -fx-text-fill: #1B5E20; -fx-font-size: 13px; -fx-font-weight: bold; -fx-cursor: hand;");

                System.out.println("Delivery location stored: Lat=" + selectedLatitude + ", Lng=" + selectedLongitude);
            }

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @FXML
    public void togglePasswordVisibility(MouseEvent event) {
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
    public void goToLogin(ActionEvent event) {
        try {
            Parent loginRoot = FXMLLoader.load(getClass().getResource("/org/example/fooddelivery/log.fxml"));
            Stage stage = (Stage) ((Node) event.getSource()).getScene().getWindow();
            stage.setTitle("Login");
            stage.setScene(new Scene(loginRoot, 900, 550));
            stage.show();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @FXML
    public void toggleConfirmPasswordVisibility(MouseEvent event) {
        boolean isHidden = hiddenConfirmPasswordField.isVisible();
        hiddenConfirmPasswordField.setVisible(!isHidden);
        visibleConfirmPasswordField.setVisible(isHidden);

        if (isHidden) {
            visibleConfirmPasswordField.requestFocus();
            visibleConfirmPasswordField.positionCaret(visibleConfirmPasswordField.getText().length());
        } else {
            hiddenConfirmPasswordField.requestFocus();
            hiddenConfirmPasswordField.positionCaret(hiddenConfirmPasswordField.getText().length());
        }
    }
}