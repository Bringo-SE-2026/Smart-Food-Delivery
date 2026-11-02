package org.example.fooddelivery.domain;
import java.util.Locale;

public enum Role {
    Customer,
    Manger;
    public static Role fromString(String value) {
        if (value == null || value.isBlank()) {
            return Customer;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.equals("manger")
                || normalized.equals("manager")
                || normalized.equals("admin")
                || normalized.equals("administrator")) {
            return Manger;
        }
        if (normalized.equals("customer")
                || normalized.equals("client")
                || normalized.equals("user")) {
            return Customer;
        }
        for (Role role : values()) {
            if (role.name().equalsIgnoreCase(value.trim())) {
                return role;
            }
        }
        return Customer;
    }
}
