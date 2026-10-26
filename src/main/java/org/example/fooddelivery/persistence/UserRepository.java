package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.presentation.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

public class UserRepository {

    private static final Logger LOGGER = Logger.getLogger(UserRepository.class.getName());
    private static final List<User> localUsers = new java.util.concurrent.CopyOnWriteArrayList<>();

    static {
        localUsers.add(new User("Nbogh", "124124.g", Role.Customer));
        localUsers.add(new User("Raneem", "1234r", Role.Manger));
    }

    public UserRepository() {
    }

    public void addUser(User user) {
        if (user == null || user.getUsername() == null || user.getUsername().isBlank()) {
            throw new IllegalArgumentException("Valid user with username is required.");
        }

        User existing = findByUsername(user.getUsername().trim());
        if (existing != null) {
            throw new IllegalArgumentException("Username '" + user.getUsername() + "' is already registered.");
        }

        String sql = "INSERT INTO users (username, password, role, full_name, phone, address, latitude, longitude) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

        if (DatabaseConnection.isConfigured()) {
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, user.getUsername().trim());
                stmt.setString(2, user.getPassword());
                stmt.setString(3, user.getRole() != null ? user.getRole().name() : Role.Customer.name());
                stmt.setString(4, user.getFullName());
                stmt.setString(5, user.getPhone());
                stmt.setString(6, user.getAddress());

                if (user.getLatitude() != null) {
                    stmt.setDouble(7, user.getLatitude());
                } else {
                    stmt.setNull(7, Types.DOUBLE);
                }

                if (user.getLongitude() != null) {
                    stmt.setDouble(8, user.getLongitude());
                } else {
                    stmt.setNull(8, Types.DOUBLE);
                }

                stmt.executeUpdate();
                LOGGER.info(() -> "User " + user.getUsername() + " registered successfully!");

            } catch (SQLException e) {
                throw new IllegalStateException("Could not register user in the database.", e);
            }
        }

        localUsers.add(user);
    }

    public void updateUser(User user) {
        if (user == null || user.getUsername() == null || user.getUsername().isBlank()) {
            throw new IllegalArgumentException("Valid user is required for profile update.");
        }

        String sql = "UPDATE users SET full_name = ?, phone = ?, address = ?, latitude = ?, longitude = ? " +
                "WHERE LOWER(username) = LOWER(?)";

        if (DatabaseConnection.isConfigured()) {
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, user.getFullName());
                stmt.setString(2, user.getPhone());
                stmt.setString(3, user.getAddress());

                if (user.getLatitude() != null) {
                    stmt.setDouble(4, user.getLatitude());
                } else {
                    stmt.setNull(4, Types.DOUBLE);
                }

                if (user.getLongitude() != null) {
                    stmt.setDouble(5, user.getLongitude());
                } else {
                    stmt.setNull(5, Types.DOUBLE);
                }

                stmt.setString(6, user.getUsername().trim());
                stmt.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("Could not update the user profile.", e);
            }
        }

        boolean replaced = false;
        for (int i = 0; i < localUsers.size(); i++) {
            if (localUsers.get(i).getUsername() != null
                    && localUsers.get(i).getUsername().equalsIgnoreCase(user.getUsername())) {
                localUsers.set(i, user);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            localUsers.add(user);
        }
    }

    public User findByUsername(String username) {
        if (username == null) {
            return null;
        }

        if (!DatabaseConnection.isConfigured()) return localUsers.stream()
                .filter(u -> u.getUsername().equalsIgnoreCase(username.trim())).findFirst().orElse(null);

        String sql = "SELECT * FROM users WHERE LOWER(username) = LOWER(?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, username.trim());
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToUser(rs);
                }
            }

        } catch (SQLException e) {
            throw new IllegalStateException("Could not look up user.", e);
        }

        return null;
    }

    public List<User> getAllUsers() {
        List<User> allUsers = new ArrayList<>();
        if (!DatabaseConnection.isConfigured()) return new ArrayList<>(localUsers);
        String sql = "SELECT * FROM users";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                allUsers.add(mapResultSetToUser(rs));
            }
            return allUsers;

        } catch (SQLException e) {
            throw new IllegalStateException("Could not load users.", e);
        }
    }

    private User mapResultSetToUser(ResultSet rs) throws SQLException {
        User user = new User();
        user.setUsername(rs.getString("username"));
        user.setPassword(rs.getString("password"));

        String roleStr = rs.getString("role");
        if (roleStr != null) {
            user.setRole(Role.valueOf(roleStr));
        }

        user.setFullName(rs.getString("full_name"));
        user.setPhone(rs.getString("phone"));
        user.setAddress(rs.getString("address"));

        double lat = rs.getDouble("latitude");
        if (!rs.wasNull()) {
            user.setLatitude(lat);
        }

        double lon = rs.getDouble("longitude");
        if (!rs.wasNull()) {
            user.setLongitude(lon);
        }

        return user;
    }
}
