package org.example.fooddelivery.presentation;

import java.util.Locale;

final class RegistrationLocation {
    record Pin(double latitude, double longitude, String address) {}

    private Pin selected;

    Pin selected() {
        return selected;
    }

    Pin select(double latitude, double longitude) {
        String address = String.format(Locale.US, "Location (%.3f, %.3f)", latitude, longitude);
        selected = new Pin(latitude, longitude, address);
        return selected;
    }

    boolean resolve(Pin pin, String address) {
        if (pin == null || selected != pin || address == null || address.isBlank()) return false;
        selected = new Pin(pin.latitude(), pin.longitude(), address);
        return true;
    }
}
