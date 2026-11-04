package org.example.fooddelivery.presentation;

import java.lang.reflect.InvocationTargetException;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;





public final class UserErrorMessages {
    public enum Operation {
        GENERAL("complete this action"), LOAD("load this information"), SAVE("save your changes"),
        CHECKOUT("place your order"), SIGN_IN("sign in"), REGISTER("create your account"),
        LOCATION("update your location"), QUOTE("calculate delivery costs"), CART("update your cart");
        private final String action;
        Operation(String action) { this.action = action; }
        private String failure() { return "Could not " + action + ". Please try again."; }
        private String databaseFailure() {
            return "Could not " + action + " because the data service is temporarily unavailable. Please try again.";
        }
    }
    private UserErrorMessages() { }


    private static final List<String> BUSINESS = List.of(
            "Username and password must not be empty", "User not found", "Invalid password",
            "Valid user with username is required.", "Valid user is required for profile update.",
            "Please wait for the selected location to finish resolving.",
            "Full name cannot be blank.", "Invalid latitude.", "Invalid longitude.",
            "Latitude and longitude must both be provided or both be null.",
            "Please sign in with a customer account.", "Please sign in with a manager account.",
            "You can only cancel your own orders.", "Select a restaurant first.", "Select a menu item first.",
            "Quantity must be at least 1.", "Quantity must be positive.", "Quantity must be greater than zero.",
            "This item is not available.", "Invalid price or quantity.", "Invalid or overflowing money amount", "Item does not belong to this restaurant.",
            "Your cart contains items from another restaurant. Clear it first to switch.",
            "This item changed. Remove it from your cart and add it again.", "Your cart is empty.",
            "Order cannot be empty. Please select at least one item.", "Invalid delivery address.",
            "Invalid menu item found in the order.", "Invalid item price.", "Order item quantity overflow.",
            "Selected restaurant is no longer available.", "Cannot place order: Restaurant is currently closed.",
            "Restaurant menu is currently unavailable.", "Invalid delivery distance.",
            "Delivery distance is outside the serviceable zone (15.0 km max).",
            "Could not resolve delivery location coordinates.",
            "Restaurant coordinates are missing or invalid; cannot validate delivery distance.",
            "Could not resolve delivery location coordinates for the specified address.",
            "Enter a valid delivery address or choose your delivery location on Home.",
            "This restaurant's location is missing or invalid. Delivery cannot be quoted.",
            "Could not resolve this delivery location. Enter a recognized address or choose your location on Home.",
            "This location is outside the 15 km delivery zone. Choose a closer delivery location.",
            "Delivered or Cancelled orders cannot be modified.",
            "Delivered, cancelled, or paid orders cannot be modified.",
            "Cannot cancel order: Paid orders cannot be cancelled.",
            "Cash payment can only be recorded while the order is out for delivery.",
            "Cannot process payment for a cancelled or delivered order.", "Order is already paid",
            "Insufficient payment amount.", "Scheduled delivery time must be in the future.",
            "Scheduled delivery time cannot be null.", "Order status cannot be null.", "Order not found",
            "Assign a driver before dispatching the order.", "Record cash payment before marking the order as Delivered.",
            "Cannot assign driver to a delivered or cancelled order", "Order already has a driver",
            "No eligible drivers available", "No eligible drivers available: selected driver was concurrently reserved.",
            "Order is no longer eligible for driver assignment.",
            "This driver is assigned to an active order and cannot be marked available.",
            "Driver ID already exists.", "Driver not found.", "Driver details are required.",
            "Driver ID must be positive.", "Driver name must not be blank.",
            "Driver distance must be finite and non-negative.", "Driver ETA must be finite and non-negative.",
            "Maximum delivery distance must be positive and finite", "Maximum order items must be positive",
            "Invalid battery percentage", "Invalid maximum range", "Maximum range must be positive and finite",
            "Invalid restaurant latitude: must be between -90 and 90.",
            "Invalid restaurant longitude: must be between -180 and 180.",
            "Select a valid restaurant location before saving.",
            "Restaurant ID must be positive.", "Restaurant name must not be blank.", "Restaurant not found.",
            "Menu item ID must be positive.", "Menu item name must not be blank.",
            "Menu item not found in this restaurant.", "Restaurant ID already exists.", "Menu item ID already exists.", "Menu item price must be a positive finite number."
    );
    private record Rule(Pattern pattern, String safeMessage) { }
    private static Rule rule(String pattern, String safe) { return new Rule(Pattern.compile(pattern), safe); }
    private static final List<Rule> DYNAMIC = List.of(
            rule("Username '[^\\r\\n]*' is already registered\\.", "This username is already registered."),
            rule("Item '[^\\r\\n]*' is currently unavailable\\.", "A cart item is currently unavailable. Please update your cart."),
            rule("Item '[^\\r\\n]*' (?:was removed from the menu|is no longer on the restaurant menu)\\.",
                    "A cart item is no longer on the restaurant menu. Please update your cart."),
            rule("(?:Price discrepancy detected for item '[^\\r\\n]*'\\.|Price or details for '[^\\r\\n]*' changed\\. Please update your cart\\.)",
                    "An item in your cart changed. Please update your cart."),
            rule("Invalid quantity for item '[^\\r\\n]*'\\. Quantity must be greater than zero\\.",
                    "Item quantity must be greater than zero."),
            rule("Invalid price for item '[^\\r\\n]*'\\.", "A cart item has an invalid price. Please update your cart."),
            rule("Order (?:with ID -?\\d+ not found\\.|not found with ID: -?\\d+)",
                    "Order not found. Please refresh the order list."),
            rule("Order total \\(\\$[^\\r\\n]*\\) is below the minimum order value \\(\\$[^\\r\\n]*\\)\\.",
                    "Your order is below the minimum order value. Please add more items."),
            rule("Distance mismatch: repricing must use the order's recorded delivery distance [^\\r\\n]*",
                    "Use the order's recorded delivery distance when updating its price."),
            rule("Submission ID '[^\\r\\n]*' cannot be reused with conflicting checkout details\\.",
                    "Checkout details changed. Please refresh your cart before trying again."),
            rule("Submission ID belongs to another customer\\.",
                    "This checkout attempt belongs to another customer. Please start a new checkout.")
    );
    private static final String STATUS = "(?:PENDING|CONFIRMED|PREPARING|READY|OUT_FOR_DELIVERY|DELIVERED|CANCELLED|null)";
    private static final Pattern TRANSITION = Pattern.compile("Invalid state transition from (" + STATUS + ") to (" + STATUS + ")");
    private static final Pattern CANCELLATION = Pattern.compile("Cannot cancel order: Order is already in '(" + STATUS + ")' state\\.");

    public static String message(Throwable error) { return message(error, Operation.GENERAL); }

    public static String message(Throwable error, Operation operation) {
        Operation context = operation == null ? Operation.GENERAL : operation;
        if (error == null) return context.failure();
        List<Throwable> chain = new ArrayList<>();
        Map<Throwable, Throwable> causes = new IdentityHashMap<>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> remaining = new ArrayDeque<>();
        remaining.add(error);
        boolean malformed = false;
        while (!remaining.isEmpty()) {
            Throwable current = remaining.removeFirst();
            if (!seen.add(current)) { malformed = true; continue; }
            chain.add(current);
            if (chain.size() == 64) { malformed = true; break; }
            try {
                Throwable cause = current.getCause();
                causes.put(current, cause);
                if (cause != null) remaining.add(cause);
                Collections.addAll(remaining, current.getSuppressed());
            } catch (RuntimeException traversalFailure) { malformed = true; }
        }

        if (chain.stream().anyMatch(SQLException.class::isInstance)) return context.databaseFailure();
        if (malformed) return context.failure();
        String business = null;
        for (Throwable current : chain) {
            if (current instanceof CompletionException || current instanceof ExecutionException
                    || current instanceof InvocationTargetException) {
                if (causes.get(current) == null) return context.failure();
                continue;
            }

            if (current instanceof ArithmeticException && "integer overflow".equals(text(current))
                    && chain.stream().anyMatch(e -> e instanceof IllegalArgumentException
                    && "Order item quantity overflow.".equals(text(e)))) continue;
            String approved = approvedBusinessMessage(current);
            if (approved == null) return context.failure();
            if (business == null) business = approved;
        }
        return business == null ? context.failure() : business;
    }

    private static String text(Throwable error) {
        try { return error.getMessage(); }
        catch (RuntimeException unreadableMessage) { return null; }
    }

    private static String approvedBusinessMessage(Throwable error) {
        if (!(error instanceof IllegalArgumentException || error instanceof IllegalStateException
                || error instanceof SecurityException || error instanceof NoSuchElementException)) return null;
        String text = text(error);
        if (text == null || text.isBlank() || text.length() > 4096) return null;
        text = text.strip();
        for (String approved : BUSINESS) if (approved.equals(text)) return approved;
        Matcher transition = TRANSITION.matcher(text);
        if (transition.matches()) return "Invalid state transition from " + transition.group(1) + " to " + transition.group(2);
        Matcher cancellation = CANCELLATION.matcher(text);
        if (cancellation.matches()) return "Cannot cancel order: Order is already in '" + cancellation.group(1) + "' state.";
        for (Rule rule : DYNAMIC) if (rule.pattern().matcher(text).matches()) return rule.safeMessage();
        return null;
    }
}
