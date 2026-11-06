package org.example.fooddelivery.presentation;

import javafx.fxml.FXML;
import javafx.geometry.NodeOrientation;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.service.CustomerProfileDraft;
import org.example.fooddelivery.service.GeocodingService;

import java.text.Bidi;
import java.util.Locale;

import javafx.fxml.FXMLLoader;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.IOException;

public class ProfileController extends CustomerPageController {
    @FXML private Label profileName;
    @FXML private Label accountUsername;
    @FXML private Label avatarInitials;
    @FXML private Label roleLabel;
    @FXML private Label fullNameValue;
    @FXML private Label usernameValue;
    @FXML private Label phoneValue;
    @FXML private Label addressValue;
    @FXML private Label feedbackLabel;
    @FXML private TextField fullNameField;
    @FXML private TextField phoneField;
    @FXML private TextField addressField;
    @FXML private Button saveProfileButton;
    @FXML private Button pickLocationButton;

    private CustomerProfileDraft draft;

    @FXML
    private void initialize() {
        fullNameField.textProperty().addListener((o, old, value) -> {
            if (draft != null) draft.setName(value);
        });
        phoneField.textProperty().addListener((o, old, value) -> {
            if (draft != null) draft.setPhone(value);
        });
        addressField.textProperty().addListener((o, old, value) -> {
            if (draft == null) return;
            boolean wasResolving = draft.isResolvingLocation();
            draft.setAddress(value);
            updateSaveButton();
            if (wasResolving && !draft.isResolvingLocation()
                    && "Resolving selected map location...".equals(feedbackLabel.getText())) {
                feedbackLabel.setText("Delivery address changed. Save Changes to apply your edits.");
            }
        });
    }

    private void updateSaveButton() {
        if (saveProfileButton != null)
            saveProfileButton.setDisable(isMutating() || (draft != null && draft.isResolvingLocation()));
    }

    @Override
    protected void onSessionReady() {
        refreshView();
    }

    private void refreshView() {
        User user = session.user();
        draft = user == null ? null : new CustomerProfileDraft(user);
        String fullName = user == null ? null : user.getFullName();
        String username = user == null ? null : user.getUsername();
        String displayName = hasText(fullName) ? fullName.trim() : value(username);
        setText(profileName, displayName);
        setText(accountUsername, value(username));
        avatarInitials.setText(initials(displayName));
        if (roleLabel != null) {
            roleLabel.setText(
                    user == null || user.getRole() == null
                            ? "Account"
                            : user.getRole() == Role.Customer ? "Customer account" : "Manager account");
        }
        setText(fullNameValue, value(fullName));
        setText(usernameValue, value(username));
        setText(phoneValue, value(user == null ? null : user.getPhone()));
        setText(addressValue, value(user == null ? null : user.getAddress()));

        if (fullNameField != null) {
            fullNameField.setText(user != null && user.getFullName() != null ? user.getFullName() : "");
        }
        if (phoneField != null) {
            phoneField.setText(user != null && user.getPhone() != null ? user.getPhone() : "");
        }
        if (addressField != null) {
            addressField.setText(user != null && user.getAddress() != null ? user.getAddress() : "");
        }
        updateSaveButton();
        if (user == null && feedbackLabel != null) {
            feedbackLabel.setText("Your session is unavailable. Please sign in again.");
        }
    }

    @FXML
    public void handleSaveProfile() {
        if (isMutating() || session == null || session.user() == null) return;
        User current = session.user();
        final User proposed;
        try {
            proposed = draft.toUser();
        } catch (RuntimeException failure) {
            feedbackLabel.setText(errorMessage(failure, UserErrorMessages.Operation.SAVE));
            return;
        }

        mutate(
                saveProfileButton != null ? saveProfileButton : profileName,
                () -> {
                    session.services().users().updateUser(proposed);
                    return proposed;
                },
                saved -> {
                    current.setFullName(saved.getFullName());
                    current.setPhone(saved.getPhone());
                    current.setAddress(saved.getAddress());
                    current.setLatitude(saved.getLatitude());
                    current.setLongitude(saved.getLongitude());
                    refreshView();
                    feedbackLabel.setText("Profile and delivery details saved.");
                },
                error -> {
                    updateSaveButton();
                    feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE));
                });
    }

    @FXML
    public void handleLocation() {
        if (isMutating() || session == null || session.user() == null) return;
        try {
            FXMLLoader loader = new FXMLLoader(CustomerNavigation.resource("MapDialog.fxml"));
            Parent root = loader.load();
            MapDialogController controller = loader.getController();
            Stage stage = new Stage();
            stage.setTitle("Select Delivery Location");
            stage.setMinWidth(520);
            stage.setMinHeight(420);
            stage.setResizable(true);
            stage.setScene(new Scene(root, 650, 520));
            stage.initOwner(profileName.getScene().getWindow());
            stage.initModality(Modality.WINDOW_MODAL);
            controller.setDialogStage(stage);
            stage.showAndWait();
            CustomerProfileDraft selectedDraft = draft;
            CustomerProfileDraft.LocationRequest request = selectedDraft.beginLocation(
                    controller.isConfirmed(), controller.getLatitude(), controller.getLongitude());
            if (request == null) return;
            feedbackLabel.setText("Resolving selected map location...");
            updateSaveButton();
            read(
                    () -> GeocodingService.getAddressFromCoordinates(request.latitude(), request.longitude()),
                    resolved -> {
                        if (draft != selectedDraft || !selectedDraft.isCurrent(request)) return;
                        try {
                            if (selectedDraft.acceptLocation(request, resolved)) {
                                addressField.setText(selectedDraft.address());
                                feedbackLabel.setText("Delivery location selected. Save Changes to apply your edits.");
                            }
                        } catch (RuntimeException failure) {
                            selectedDraft.rejectLocation(request);
                            feedbackLabel.setText(errorMessage(failure, UserErrorMessages.Operation.LOCATION));
                        }
                        updateSaveButton();
                    },
                    error -> {
                        if (draft == selectedDraft && selectedDraft.rejectLocation(request)) {
                            updateSaveButton();
                            feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.LOCATION));
                        }
                    });
        } catch (IOException | RuntimeException e) {
            feedbackLabel.setText(errorMessage(e, UserErrorMessages.Operation.LOCATION));
        }
    }

    private static void setText(Label label, String text) {
        if (label == null) return;
        label.setText(text);
        Tooltip tooltip = new Tooltip(text);
        tooltip.setWrapText(true);
        tooltip.setMaxWidth(500);
        label.setTooltip(tooltip);
        label.setNodeOrientation(new Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()
                ? NodeOrientation.LEFT_TO_RIGHT : NodeOrientation.RIGHT_TO_LEFT);
    }

    private static boolean hasText(String text) {
        return text != null && !text.isBlank();
    }

    private static String value(String text) {
        return hasText(text) ? text.trim() : "Not provided";
    }

    private static String initials(String name) {
        if (name.equals("Not provided")) return "?";
        String[] words = name.trim().split("\\s+");
        String first = new String(Character.toChars(words[0].codePointAt(0)));
        String last = words.length > 1
                ? new String(Character.toChars(words[words.length - 1].codePointAt(0))) : "";
        return (first + last).toUpperCase(Locale.ROOT);
    }
}
