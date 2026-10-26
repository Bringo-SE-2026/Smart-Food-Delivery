package org.example.fooddelivery.presentation;

import javafx.fxml.FXML;
import javafx.geometry.NodeOrientation;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;

import java.text.Bidi;
import java.util.Locale;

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

    @Override
    protected void onSessionReady() {
        User user = session.user();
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
        feedbackLabel.setText(user == null ? "Your session is unavailable. Please sign in again." : "");
    }

    private static void setText(Label label, String text) {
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
