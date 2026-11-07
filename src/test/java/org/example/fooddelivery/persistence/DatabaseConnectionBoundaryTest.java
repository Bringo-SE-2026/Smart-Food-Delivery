package org.example.fooddelivery.persistence;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DatabaseConnectionBoundaryTest {
    @BeforeEach
    void setUp() {
        assertTrue(Boolean.getBoolean("bringo.tests.disableDatabase"));
        DatabaseConnection.resetConnectionState();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    @Test
    void testExplicitUrlDoesNotBypassDatabaseIsolation() {
        DatabaseConnection.setDatabaseUrlForTesting("jdbc:bringo-test:unused");

        assertFalse(DatabaseConnection.isConfigured());
        SQLException failure = assertThrows(SQLException.class, DatabaseConnection::getConnection);

        assertEquals("Database access is disabled for tests.", failure.getMessage());
    }

    @Test
    void testInjectedSupplierTakesPrecedenceAndLeavesConnectionOwnershipToCaller() throws Exception {
        Connection connection = mock(Connection.class);
        DatabaseConnection.ConnectionSupplier supplier = mock(DatabaseConnection.ConnectionSupplier.class);
        when(supplier.get()).thenReturn(connection);
        DatabaseConnection.setDatabaseUrlForTesting("jdbc:bringo-test:unused");
        DatabaseConnection.setConnectionSupplier(supplier);

        assertTrue(DatabaseConnection.hasCustomConnectionSupplier());
        assertTrue(DatabaseConnection.isConfigured());
        assertSame(connection, DatabaseConnection.getConnection());

        verify(supplier).get();
        verifyNoInteractions(connection);
    }

    @Test
    void testSupplierFailurePropagatesWithoutFallingBackToUrl() throws Exception {
        SQLException unavailable = new SQLException("Injected connection unavailable");
        DatabaseConnection.ConnectionSupplier supplier = mock(DatabaseConnection.ConnectionSupplier.class);
        when(supplier.get()).thenThrow(unavailable);
        DatabaseConnection.setDatabaseUrlForTesting("jdbc:bringo-test:unused");
        DatabaseConnection.setConnectionSupplier(supplier);

        SQLException failure = assertThrows(SQLException.class, DatabaseConnection::getConnection);

        assertSame(unavailable, failure);
        verify(supplier).get();
    }

    @Test
    void testResetClearsInjectedSupplierAndRestoresDatabaseIsolation() throws Exception {
        DatabaseConnection.ConnectionSupplier supplier = mock(DatabaseConnection.ConnectionSupplier.class);
        DatabaseConnection.setConnectionSupplier(supplier);
        assertTrue(DatabaseConnection.isConfigured());

        DatabaseConnection.resetConnectionState();

        assertFalse(DatabaseConnection.hasCustomConnectionSupplier());
        assertFalse(DatabaseConnection.isConfigured());
        SQLException failure = assertThrows(SQLException.class, DatabaseConnection::getConnection);
        assertEquals("Database access is disabled for tests.", failure.getMessage());
        verifyNoInteractions(supplier);
    }
}
