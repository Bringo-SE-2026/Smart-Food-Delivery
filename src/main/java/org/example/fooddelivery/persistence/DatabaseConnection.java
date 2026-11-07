package org.example.fooddelivery.persistence;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class DatabaseConnection {
    @FunctionalInterface
    public interface ConnectionSupplier {
        Connection get() throws SQLException;
    }

    private static volatile ConnectionSupplier connectionSupplier;
    private static volatile String databaseUrlForTesting;

    private DatabaseConnection() { }

    public static boolean hasCustomConnectionSupplier() {
        return connectionSupplier != null;
    }

    public static void setConnectionSupplier(ConnectionSupplier supplier) {
        connectionSupplier = supplier;
    }

    public static void setDatabaseUrlForTesting(String url) {
        databaseUrlForTesting = url;
    }

    public static void resetConnectionState() {
        connectionSupplier = null;
        databaseUrlForTesting = null;
    }


    public static boolean isConfigured() {
        if (connectionSupplier != null) return true;
        if (Boolean.getBoolean("bringo.tests.disableDatabase")) return false;
        String url = databaseUrlForTesting != null ? databaseUrlForTesting : System.getenv("BRINGO_DB_URL");
        return url != null && !url.isBlank();
    }

    public static Connection getConnection() throws SQLException {
        ConnectionSupplier custom = connectionSupplier;
        if (custom != null) return custom.get();
        if (Boolean.getBoolean("bringo.tests.disableDatabase")) {
            throw new SQLException("Database access is disabled for tests.");
        }
        String url = databaseUrlForTesting != null ? databaseUrlForTesting : System.getenv("BRINGO_DB_URL");
        if (url == null || url.isBlank()) {
            throw new SQLException("Database mode is not configured. Set BRINGO_DB_URL to use PostgreSQL.");
        }
        return DriverManager.getConnection(url);
    }

    public static void clearTemporaryStorage() {
        UserRepository.resetSharedStorage();
        RestaurantRepository.resetSharedStorage();
        DriverRepository.resetSharedStorage();
        OrderRepository.resetSharedStorage();
        NotificationRepository.resetSharedStorage();
    }
}
