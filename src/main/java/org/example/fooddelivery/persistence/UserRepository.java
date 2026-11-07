package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.service.OrderService;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

public class UserRepository {

    private static final Logger LOGGER = Logger.getLogger(UserRepository.class.getName());
    private static final List<User> SHARED_USERS = new ArrayList<>();
    private final List<User> users;
    private final boolean shared;

    static {
        resetSharedStorage();
    }

    public UserRepository() {
        this(true);
    }

    public UserRepository(boolean shared) {
        this.shared = shared;
        if (shared) {
            this.users = SHARED_USERS;
        } else {
            this.users = new ArrayList<>();
            seedDefaultUsers(this.users);
        }
    }

    private boolean shouldUseDatabase() {
        return shared ? DatabaseConnection.isConfigured() : DatabaseConnection.hasCustomConnectionSupplier();
    }

    public static UserRepository createIsolated() {
        return new UserRepository(false);
    }

    public static synchronized void resetSharedStorage() {
        SHARED_USERS.clear();
        seedDefaultUsers(SHARED_USERS);
    }

    public static synchronized void clearOnClose() {
        SHARED_USERS.clear();
    }

    private static void seedDefaultUsers(List<User> target) {
        User nbogh = new User("Nbogh", "124124.g", Role.Customer, "Nbogh", "0599000001", 32.2211, 35.2544);
        nbogh.setAddress("Nablus");
        User raneem = new User("Raneem", "1234r", Role.Manger, "Raneem", "0599000002", 32.2211, 35.2544);
        raneem.setAddress("Nablus");
        User ahmad = new User("Ahmad", "123123", Role.Customer, "Ahmad", "0599000003", 32.2211, 35.2544);
        ahmad.setAddress("Nablus");
        target.add(nbogh);
        target.add(raneem);
        target.add(ahmad);
    }

    public void addUser(User user) {
        if (user == null || user.getUsername() == null || user.getUsername().isBlank()) {
            throw new IllegalArgumentException("Valid user with username is required.");
        }
        synchronized (UserRepository.class) {
            String cleanUsername = user.getUsername().trim();
            user.setUsername(cleanUsername);
            if (user.getRole() == null) {
                user.setRole(Role.Customer);
            }
            validateUserCoordinatesAndAddress(user);

            if (hasLocalUsername(cleanUsername) || findByUsername(cleanUsername) != null) {
                throw new IllegalArgumentException("Username '" + cleanUsername + "' is already registered.");
            }

            if (shouldUseDatabase()) {
                String sql = "INSERT INTO users (username, password, role, full_name, phone, address, latitude, longitude) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

                try (Connection conn = DatabaseConnection.getConnection();
                     PreparedStatement stmt = conn.prepareStatement(sql)) {

                    stmt.setString(1, cleanUsername);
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
                    if (!conn.getAutoCommit()) {
                        conn.commit();
                    }
                    LOGGER.info(() -> "User " + cleanUsername + " registered successfully!");

                } catch (SQLException e) {
                    if ("23505".equals(e.getSQLState())
                            || (e.getMessage() != null && e.getMessage().toLowerCase().contains("duplicate"))) {
                        throw new IllegalArgumentException("Username '" + cleanUsername + "' is already registered.", e);
                    }
                    throw new IllegalStateException("Failed to save user to database: " + e.getMessage(), e);
                }
            }

            cacheInMemory(copyUser(user));
        }
    }

    private boolean hasLocalUsername(String username) {
        synchronized (users) {
            for (User u : users) {
                if (u.getUsername() != null && u.getUsername().trim().equalsIgnoreCase(username)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void validateUserCoordinatesAndAddress(User user) {
        if (user.getAddress() != null && !OrderService.isMeaningfulAddress(user.getAddress())) {
            throw new IllegalArgumentException("Invalid delivery address.");
        }
        if (user.getLatitude() != null) {
            double lat = user.getLatitude();
            if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
                throw new IllegalArgumentException("Invalid latitude.");
            }
        }
        if (user.getLongitude() != null) {
            double lon = user.getLongitude();
            if (!Double.isFinite(lon) || lon < -180.0 || lon > 180.0) {
                throw new IllegalArgumentException("Invalid longitude.");
            }
        }
        if ((user.getLatitude() == null) != (user.getLongitude() == null)) {
            throw new IllegalArgumentException("Latitude and longitude must both be provided or both be null.");
        }
    }

    private static User copyUser(User source) {
        if (source == null) return null;
        User copy = new User(
                source.getUsername(),
                source.getPassword(),
                source.getRole(),
                source.getFullName(),
                source.getPhone(),
                source.getLatitude(),
                source.getLongitude());
        copy.setAddress(source.getAddress());
        return copy;
    }

    public void updateUser(User user) {
        if (user == null || user.getUsername() == null || user.getUsername().isBlank()) {
            throw new IllegalArgumentException("Valid user is required for profile update.");
        }
        if (user.getFullName() != null && user.getFullName().trim().isEmpty()) {
            throw new IllegalArgumentException("Full name cannot be blank.");
        }
        validateUserCoordinatesAndAddress(user);

        String cleanUsername = user.getUsername().trim();
        user.setUsername(cleanUsername);

        if (shouldUseDatabase()) {
            String updateSql = "UPDATE users SET full_name = ?, phone = ?, address = ?, latitude = ?, longitude = ? " +
                    "WHERE LOWER(TRIM(username)) = LOWER(TRIM(?))";
            String upsertSql = "INSERT INTO users (username, password, role, full_name, phone, address, latitude, longitude) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
                    "ON CONFLICT (username) DO UPDATE SET " +
                    "full_name = EXCLUDED.full_name, phone = EXCLUDED.phone, address = EXCLUDED.address, " +
                    "latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude";

            try (Connection conn = DatabaseConnection.getConnection()) {
                int updatedRows;
                try (PreparedStatement updateStmt = conn.prepareStatement(updateSql)) {
                    updateStmt.setString(1, user.getFullName());
                    updateStmt.setString(2, user.getPhone());
                    updateStmt.setString(3, user.getAddress());
                    if (user.getLatitude() != null) {
                        updateStmt.setDouble(4, user.getLatitude());
                    } else {
                        updateStmt.setNull(4, Types.DOUBLE);
                    }
                    if (user.getLongitude() != null) {
                        updateStmt.setDouble(5, user.getLongitude());
                    } else {
                        updateStmt.setNull(5, Types.DOUBLE);
                    }
                    updateStmt.setString(6, cleanUsername);
                    updatedRows = updateStmt.executeUpdate();
                }

                if (updatedRows == 0 && user.getPassword() != null && !user.getPassword().isEmpty()) {
                    try (PreparedStatement upsertStmt = conn.prepareStatement(upsertSql)) {
                        upsertStmt.setString(1, cleanUsername);
                        upsertStmt.setString(2, user.getPassword());
                        upsertStmt.setString(3, user.getRole() != null ? user.getRole().name() : Role.Customer.name());
                        upsertStmt.setString(4, user.getFullName());
                        upsertStmt.setString(5, user.getPhone());
                        upsertStmt.setString(6, user.getAddress());
                        if (user.getLatitude() != null) {
                            upsertStmt.setDouble(7, user.getLatitude());
                        } else {
                            upsertStmt.setNull(7, Types.DOUBLE);
                        }
                        if (user.getLongitude() != null) {
                            upsertStmt.setDouble(8, user.getLongitude());
                        } else {
                            upsertStmt.setNull(8, Types.DOUBLE);
                        }
                        if (upsertStmt.executeUpdate() == 0) {
                            throw new IllegalStateException("User profile was not saved: fallback insertion affected no rows.");
                        }
                    }
                } else if (updatedRows == 0) {
                    throw new IllegalStateException("User profile was not saved: no matching user and fallback insertion is not permitted.");
                }

                if (!conn.getAutoCommit()) {
                    conn.commit();
                }
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to update user in database: " + e.getMessage(), e);
            }
        }

        cacheInMemory(copyUser(user));
    }

    public User findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        String trimmed = username.trim();

        if (shouldUseDatabase()) {
            String sql = "SELECT username, password, role, full_name, phone, address, latitude, longitude " +
                    "FROM users WHERE LOWER(TRIM(username)) = LOWER(TRIM(?))";
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, trimmed);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        User dbUser = mapResultSetToUser(rs);
                        cacheInMemory(copyUser(dbUser));
                        return dbUser;
                    }
                }
                return null;
            } catch (SQLException e) {
                throw new IllegalStateException("Failed to query user from database: " + e.getMessage(), e);
            }
        }

        synchronized (users) {
            for (User user : users) {
                if (user.getUsername() != null && user.getUsername().trim().equalsIgnoreCase(trimmed)) {
                    return copyUser(user);
                }
            }
        }

        return null;
    }

    private void cacheInMemory(User user) {
        if (user == null || user.getUsername() == null) {
            return;
        }
        synchronized (users) {
            for (int i = 0; i < users.size(); i++) {
                if (users.get(i).getUsername() != null
                        && users.get(i).getUsername().equalsIgnoreCase(user.getUsername())) {
                    users.set(i, user);
                    return;
                }
            }
            users.add(user);
        }
    }

    public List<User> getAllUsers() {
        if (shouldUseDatabase()) {
            List<User> allUsers = new ArrayList<>();
            String sql = "SELECT * FROM users";

            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql);
                 ResultSet rs = stmt.executeQuery()) {

                while (rs.next()) {
                    User mapped = mapResultSetToUser(rs);
                    allUsers.add(mapped);
                }
                synchronized (users) {
                    users.clear();
                    for (User u : allUsers) {
                        users.add(copyUser(u));
                    }
                }
                return allUsers;

            } catch (SQLException e) {
                throw new IllegalStateException("Failed to fetch users from database: " + e.getMessage(), e);
            }
        }

        synchronized (users) {
            List<User> copies = new ArrayList<>(users.size());
            for (User u : users) {
                copies.add(copyUser(u));
            }
            return copies;
        }
    }

    private User mapResultSetToUser(ResultSet rs) throws SQLException {
        User user = new User();
        String uname = rs.getString("username");
        user.setUsername(uname != null ? uname.trim() : null);
        user.setPassword(rs.getString("password"));

        String roleStr = rs.getString("role");
        user.setRole(Role.fromString(roleStr));

        try {
            user.setFullName(rs.getString("full_name"));
        } catch (SQLException ignored) {
        }
        try {
            user.setPhone(rs.getString("phone"));
        } catch (SQLException ignored) {
        }
        try {
            user.setAddress(rs.getString("address"));
        } catch (SQLException ignored) {
        }

        try {
            double lat = rs.getDouble("latitude");
            if (!rs.wasNull()) {
                user.setLatitude(lat);
            }
        } catch (SQLException ignored) {
        }

        try {
            double lon = rs.getDouble("longitude");
            if (!rs.wasNull()) {
                user.setLongitude(lon);
            }
        } catch (SQLException ignored) {
        }

        return user;
    }
}
