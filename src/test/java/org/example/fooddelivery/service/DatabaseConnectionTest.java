package org.example.fooddelivery.service;


import org.example.fooddelivery.persistence.DatabaseConnection;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

public class DatabaseConnectionTest {

        @Test
        void mavenTestsEnableDatabaseIsolation() {
            assertTrue(Boolean.getBoolean("bringo.tests.disableDatabase"),
                    "Run through Maven so database isolation is enabled.");
        }

        @Test
        void testsNeverSelectConfiguredDatabaseMode() {
            assertTrue(Boolean.getBoolean("bringo.tests.disableDatabase"));
            assertFalse(DatabaseConnection.isConfigured());
        }

        @Test
        void directConnectionAttemptsAreRejectedInTests() {
            assertTrue(Boolean.getBoolean("bringo.tests.disableDatabase"));
            SQLException failure = assertThrows(SQLException.class, DatabaseConnection::getConnection);
            assertEquals("Database access is disabled for tests.", failure.getMessage());
        }
    }
