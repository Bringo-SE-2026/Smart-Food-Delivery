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
    private static final List<User> localUsers = new ArrayList<>();

    static {
        localUsers.add(new User("Nbogh", "124124.g", Role.Customer));
        localUsers.add(new User("Raneem", "1234r", Role.Manger));
    }

    public UserRepository() {
    }

    public void addUser(User user) {
        if (user == null) {
            return;
        }

        localUsers.add(user);

        String sql = "INSERT INTO users (username, password, role, full_name, phone, address, latitude, longitude) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (username) DO UPDATE SET " +
                "password = EXCLUDED.password, role = EXCLUDED.role, full_name = EXCLUDED.full_name, " +
                "phone = EXCLUDED.phone, address = EXCLUDED.address, latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, user.getUsername());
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
            LOGGER.info(() -> "User " + user.getUsername() + " saved successfully with full details!");

        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Failed to save user to database, saved locally: {0}", e.getMessage());
        }
    }

    public User findByUsername(String username) {
        if (username == null) {
            return null;
        }

        String sql = "SELECT * FROM users WHERE username = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, username);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToUser(rs);
                }
            }

        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Failed to query database, checking local cache: {0}", e.getMessage());
        }

        for (User user : localUsers) {
            if (user.getUsername() != null && user.getUsername().equals(username)) {
                return user;
            }
        }

        return null;
    }

    public List<User> getAllUsers() {
        List<User> allUsers = new ArrayList<>();
        String sql = "SELECT * FROM users";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                allUsers.add(mapResultSetToUser(rs));
            }
            return allUsers;

        } catch (SQLException e) {
            LOGGER.log(Level.WARNING, "Failed to fetch users from database: {0}", e.getMessage());
            return new ArrayList<>(localUsers);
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