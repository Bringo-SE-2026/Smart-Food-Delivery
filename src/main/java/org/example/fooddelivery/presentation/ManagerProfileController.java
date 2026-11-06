package org.example.fooddelivery.presentation;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;

import org.example.fooddelivery.domain.User;

import java.util.Locale;

public class ManagerProfileController extends ManagerPageController {
    @FXML private Label avatarInitials, profileName, accountUsername, usernameValue;
    @FXML private TextField fullNameField, phoneField, addressField;
    @FXML private Button saveProfileButton, backDashboardButton;
    @FXML private Label feedbackLabel;

    @Override
    protected void onSessionReady() {
        refreshView();
    }

    private void refreshView() {
        User user = session.user();
        String fullName =
                user.getFullName() != null && !user.getFullName().isBlank()
                        ? user.getFullName().trim()
                        : user.getUsername();
        profileName.setText(fullName);
        accountUsername.setText(user.getUsername());
        usernameValue.setText(user.getUsername());
        avatarInitials.setText(initials(fullName));

        fullNameField.setText(user.getFullName() == null ? "" : user.getFullName());
        phoneField.setText(user.getPhone() == null ? "" : user.getPhone());
        addressField.setText(user.getAddress() == null ? "" : user.getAddress());
    }

    private static String initials(String name) {
        if (name == null || name.isBlank()) return "M";
        String[] words = name.trim().split("\\s+");
        String first = new String(Character.toChars(words[0].codePointAt(0)));
        String last =
                words.length > 1
                        ? new String(Character.toChars(words[words.length - 1].codePointAt(0)))
                        : "";
        return (first + last).toUpperCase(Locale.ROOT);
    }

    @FXML
    public void handleSaveProfile() {
        if (isMutating()) return;
        User current = session.user();
        String newName = fullNameField.getText() == null ? "" : fullNameField.getText().trim();
        String newPhone = phoneField.getText() == null ? "" : phoneField.getText().trim();
        String newAddress = addressField.getText() == null ? "" : addressField.getText().trim();

        User draft =
                new User(
                        current.getUsername(),
                        current.getPassword(),
                        current.getRole(),
                        newName,
                        newPhone,
                        current.getLatitude(),
                        current.getLongitude());
        draft.setAddress(newAddress);

        mutate(
                saveProfileButton,
                () -> {
                    session.services().users().updateUser(draft);
                    return draft;
                },
                saved -> {
                    current.setFullName(saved.getFullName());
                    current.setPhone(saved.getPhone());
                    current.setAddress(saved.getAddress());
                    refreshView();
                    feedbackLabel.setText("Profile updated.");
                },
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }
}