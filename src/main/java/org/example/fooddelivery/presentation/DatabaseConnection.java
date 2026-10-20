package org.example.fooddelivery.presentation;


import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public class DatabaseConnection {

    private static final String URL = "jdbc:postgresql://ep-weathered-snow-b5tr8kpw-pooler.c-7.us-east-2.aws.neon.tech/neondb?user=neondb_owner&password=npg_aWf9gkeB0Uiu&sslmode=require&channelBinding=require";

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(URL);
    }
}