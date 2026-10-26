package org.example.fooddelivery.presentation;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class DatabaseConnection {
    private DatabaseConnection() { }

    public static boolean isConfigured() {
        String url = System.getenv("BRINGO_DB_URL");
        return url != null && !url.isBlank();
    }

    public static Connection getConnection() throws SQLException {
        String url = System.getenv("BRINGO_DB_URL");
        if (url == null || url.isBlank()) {
            throw new SQLException("Database mode is not configured. Set BRINGO_DB_URL to use PostgreSQL.");
        }
        return DriverManager.getConnection(url);
    }
}
