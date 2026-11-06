package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import java.util.Objects;

public final class CustomerProfileDraft {
    public record LocationRequest(double latitude, double longitude) { }
    private final String username, password;
    private final Role role;
    private String name, phone, address, coordinateAddress;
    private Double latitude, longitude;
    private LocationRequest pending;

    public CustomerProfileDraft(User saved) {
        Objects.requireNonNull(saved);
        username = saved.getUsername(); password = saved.getPassword(); role = saved.getRole();
        name = text(saved.getFullName()); phone = text(saved.getPhone()); address = text(saved.getAddress());
        coordinateAddress = clean(address);
        if (coordinateAddress != null) { latitude = saved.getLatitude(); longitude = saved.getLongitude(); }
    }

    public String name() { return name; }
    public String phone() { return phone; }
    public String address() { return address; }
    public boolean isResolvingLocation() { return pending != null; }
    public void setName(String value) { name = text(value); }
    public void setPhone(String value) { phone = text(value); }

    public void setAddress(String value) {
        String replacement = text(value);
        if (address.equals(replacement)) return;
        pending = null;
        if (!sameAddress(address, replacement)) {
            latitude = null; longitude = null; coordinateAddress = null;
        }
        address = replacement;
    }

    public LocationRequest beginLocation(boolean confirmed, Double lat, Double lon) {
        if (!confirmed || lat == null || lon == null) return null;
        validateCoordinates(lat, lon);
        pending = new LocationRequest(lat, lon);
        return pending;
    }

    public boolean isCurrent(LocationRequest request) { return request != null && pending == request; }

    public boolean acceptLocation(LocationRequest request, String resolvedAddress) {
        if (!isCurrent(request)) return false;
        String resolved = clean(resolvedAddress);
        if (resolved == null || !OrderService.isMeaningfulAddress(resolved))
            throw new IllegalArgumentException("Invalid delivery address.");
        address = resolved; coordinateAddress = resolved;
        latitude = request.latitude(); longitude = request.longitude(); pending = null;
        return true;
    }

    public boolean rejectLocation(LocationRequest request) {
        if (!isCurrent(request)) return false;
        pending = null;
        return true;
    }

    public User toUser() {
        if (isResolvingLocation())
            throw new IllegalStateException("Please wait for the selected location to finish resolving.");
        if (name.isBlank()) throw new IllegalArgumentException("Full name cannot be blank.");
        String savedAddress = clean(address);
        if (savedAddress != null && !OrderService.isMeaningfulAddress(savedAddress))
            throw new IllegalArgumentException("Invalid delivery address.");
        Double lat = null, lon = null;
        if (savedAddress != null && sameAddress(savedAddress, coordinateAddress)
                && (latitude != null || longitude != null)) {
            lat = latitude; lon = longitude;
        } else if (savedAddress != null) {
            double[] resolved = CustomerServices.resolveDestinationCoordinates(null, savedAddress);
            if (resolved != null) { lat = resolved[0]; lon = resolved[1]; }
        }
        validateCoordinates(lat, lon);
        User candidate = new User(username, password, role, name.trim(), phone.trim(), lat, lon);
        candidate.setAddress(savedAddress);
        return candidate;
    }

    private static void validateCoordinates(Double lat, Double lon) {
        if (lat != null && (!Double.isFinite(lat) || lat < -90 || lat > 90))
            throw new IllegalArgumentException("Invalid latitude.");
        if (lon != null && (!Double.isFinite(lon) || lon < -180 || lon > 180))
            throw new IllegalArgumentException("Invalid longitude.");
        if ((lat == null) != (lon == null))
            throw new IllegalArgumentException("Latitude and longitude must both be provided or both be null.");
    }
    private static String text(String value) { return value == null ? "" : value; }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static boolean sameAddress(String a, String b) {
        String left = clean(a), right = clean(b);
        return left == null ? right == null : right != null && left.equalsIgnoreCase(right);
    }
}