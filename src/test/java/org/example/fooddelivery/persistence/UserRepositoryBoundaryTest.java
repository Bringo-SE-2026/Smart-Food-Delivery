package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserRepositoryBoundaryTest {
    private UserRepository users;
    @BeforeEach void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        users = UserRepository.createIsolated();
    }
    @AfterEach void tearDown() { DatabaseConnection.resetConnectionState(); }

    private User draft(String username) {
        return new User(username, "fixture", Role.Customer, "Customer", "059", null, null);
    }

    @Test void testMissingUserIdentityRejectsBothWriteEntryPoints() {
        List<User> invalid = Arrays.asList(null, draft(null), draft(" \t"));
        int count = users.getAllUsers().size();
        for (User user : invalid) {
            assertThrows(IllegalArgumentException.class, () -> users.addUser(user));
            assertThrows(IllegalArgumentException.class, () -> users.updateUser(user));
        }
        assertEquals(count, users.getAllUsers().size());
    }

    @Test void testCoordinateValidationRejectsEachLatitudeBoundaryWithoutCaching() {
        for (double bad : new double[]{Double.NaN, -90.1, 90.1}) {
            User user = draft("invalid-lat"); user.setLatitude(bad); user.setLongitude(0.0);
            assertEquals("Invalid latitude.", assertThrows(IllegalArgumentException.class, () -> users.addUser(user)).getMessage());
            assertNull(users.findByUsername("invalid-lat"));
        }
    }

    @Test void testCoordinateValidationRejectsEachLongitudeBoundaryWithoutCaching() {
        for (double bad : new double[]{Double.NaN, -180.1, 180.1}) {
            User user = draft("invalid-lon"); user.setLatitude(0.0); user.setLongitude(bad);
            assertEquals("Invalid longitude.", assertThrows(IllegalArgumentException.class, () -> users.updateUser(user)).getMessage());
            assertNull(users.findByUsername("invalid-lon"));
        }
    }

    @Test void testEitherIncompleteCoordinatePairIsRejected() {
        for (boolean latitudeOnly : new boolean[]{true, false}) {
            User user = draft("partial");
            user.setLatitude(latitudeOnly ? 0.0 : null);
            user.setLongitude(latitudeOnly ? null : 0.0);
            assertThrows(IllegalArgumentException.class, () -> users.addUser(user));
            assertNull(users.findByUsername("partial"));
        }
    }

    @Test void testBlankFullNameRejectsProfileUpdateButNullNameRemainsSupported() {
        User user = draft("new-profile"); user.setFullName(" \t");
        assertThrows(IllegalArgumentException.class, () -> users.updateUser(user));
        user.setFullName(null);
        users.updateUser(user);
        assertNull(users.findByUsername("new-profile").getFullName());
    }

    @Test void testMissingLookupIdentityReturnsNoUser() {
        assertNull(users.findByUsername(null));
        assertNull(users.findByUsername(" \t"));
    }

    @Test void testRegistrationTrimsUsernameAndDefaultsMissingRole() {
        User user = draft("  default-role  "); user.setRole(null);
        users.addUser(user);
        assertEquals("default-role", user.getUsername());
        assertEquals(Role.Customer, users.findByUsername(" DEFAULT-ROLE ").getRole());
    }

    private class Jdbc {
        final Connection connection = mock(Connection.class);
        final PreparedStatement statement = mock(PreparedStatement.class);
        final ResultSet rows = mock(ResultSet.class);
        Jdbc(boolean autoCommit) throws SQLException {
            when(connection.prepareStatement(anyString())).thenReturn(statement);
            when(connection.getAutoCommit()).thenReturn(autoCommit);
            when(statement.executeQuery()).thenReturn(rows);
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    @Test void testJdbcRegistrationBindsNullableAndPresentCoordinatesAndCommitsWhenNeeded() throws Exception {
        for (boolean present : new boolean[]{false, true}) {
            Jdbc jdbc = new Jdbc(present);
            User user = draft("jdbc-registration");
            if (present) { user.setLatitude(0.0); user.setLongitude(0.0); }
            users.addUser(user);
            verify(jdbc.statement).executeUpdate();
            if (present) {
                verify(jdbc.statement).setDouble(7, 0.0); verify(jdbc.statement).setDouble(8, 0.0);
                verify(jdbc.connection, never()).commit();
            } else {
                verify(jdbc.statement).setNull(7, Types.DOUBLE); verify(jdbc.statement).setNull(8, Types.DOUBLE);
                verify(jdbc.connection).commit();
            }
            DatabaseConnection.setConnectionSupplier(null);
            assertNotNull(users.findByUsername("jdbc-registration"));
            users = UserRepository.createIsolated();
        }
    }

    @Test void testRegistrationRecognizesDuplicateMessageWithoutSqlState() throws Exception {
        Jdbc jdbc = new Jdbc(true);
        SQLException failure = new SQLException("duplicate key");
        when(jdbc.statement.executeUpdate()).thenThrow(failure);
        assertSame(failure, assertThrows(IllegalArgumentException.class, () -> users.addUser(draft("duplicate-write"))).getCause());
        DatabaseConnection.setConnectionSupplier(null);
        assertNull(users.findByUsername("duplicate-write"));
    }

    @Test void testRegistrationUnknownSqlFailurePreservesCauseAndDoesNotCache() throws Exception {
        for (String message : Arrays.asList(null, "unavailable")) {
            Jdbc jdbc = new Jdbc(true);
            SQLException failure = new SQLException(message);
            when(jdbc.statement.executeUpdate()).thenThrow(failure);
            assertSame(failure, assertThrows(IllegalStateException.class, () -> users.addUser(draft("failed-write"))).getCause());
            DatabaseConnection.setConnectionSupplier(null);
            assertNull(users.findByUsername("failed-write"));
        }
    }

    @Test void testMissingDatabaseProfileWithoutPasswordDoesNotAttemptUpsert() throws Exception {
        int cacheSize = users.getAllUsers().size();
        for (String password : Arrays.asList(null, "")) {
            Jdbc jdbc = new Jdbc(true);
            User user = draft("missing-profile"); user.setPassword(password);
            assertThrows(IllegalStateException.class, () -> users.updateUser(user));
            verify(jdbc.connection, times(1)).prepareStatement(anyString());
            verify(jdbc.statement, times(1)).executeUpdate();
            verify(jdbc.statement).setNull(4, Types.DOUBLE);
            verify(jdbc.statement).setNull(5, Types.DOUBLE);
            verify(jdbc.connection, never()).commit();
            DatabaseConnection.setConnectionSupplier(null);
            assertNull(users.findByUsername("missing-profile"));
            assertEquals(cacheSize, users.getAllUsers().size());
        }
    }

    @Test void testMissingDatabaseProfileWithPasswordUsesFallbackUpsert() throws Exception {
        for (boolean coordinates : new boolean[]{false, true}) {
            Jdbc jdbc = new Jdbc(false);
            when(jdbc.statement.executeUpdate()).thenReturn(0, 1);
            User user = draft("fallback-profile"); user.setRole(null);
            if (coordinates) { user.setLatitude(0.0); user.setLongitude(0.0); }
            users.updateUser(user);
            verify(jdbc.connection).prepareStatement(startsWith("INSERT INTO users"));
            verify(jdbc.statement).setString(3, "Customer");
            if (coordinates) {
                verify(jdbc.statement).setDouble(4, 0.0); verify(jdbc.statement).setDouble(5, 0.0);
                verify(jdbc.statement).setDouble(7, 0.0); verify(jdbc.statement).setDouble(8, 0.0);
            } else {
                verify(jdbc.statement).setNull(7, Types.DOUBLE); verify(jdbc.statement).setNull(8, Types.DOUBLE);
            }
            verify(jdbc.connection).commit();
        }
    }

    @Test void testExistingDatabaseProfileDoesNotUseFallbackInsert() throws Exception {
        Jdbc jdbc = new Jdbc(false);
        when(jdbc.statement.executeUpdate()).thenReturn(1);
        users.updateUser(draft("existing-profile"));
        verify(jdbc.connection, never()).prepareStatement(startsWith("INSERT"));
        verify(jdbc.connection).commit();
    }

    @Test void testNullableJdbcColumnsMapWithoutInventingUserIdentityOrCoordinates() throws Exception {
        Jdbc jdbc = new Jdbc(true);
        when(jdbc.rows.next()).thenReturn(true, false);
        when(jdbc.rows.wasNull()).thenReturn(true);
        List<User> loaded = users.getAllUsers();
        assertEquals(1, loaded.size());
        assertNull(loaded.get(0).getUsername());
        assertNull(loaded.get(0).getLatitude());
        assertNull(loaded.get(0).getLongitude());
        assertEquals(Role.Customer, loaded.get(0).getRole());
        DatabaseConnection.setConnectionSupplier(null);
        assertNull(users.findByUsername("missing"));
        users.addUser(draft("valid-after-null-row"));
        assertNotNull(users.findByUsername("valid-after-null-row"));
    }

    @Test void testOptionalJdbcProfileColumnsCanBeAbsent() throws Exception {
        Jdbc jdbc = new Jdbc(true);
        when(jdbc.rows.next()).thenReturn(true, false);
        when(jdbc.rows.getString("username")).thenReturn(" legacy ");
        for (String column : List.of("full_name", "phone", "address")) {
            when(jdbc.rows.getString(column)).thenThrow(new SQLException("optional column absent"));
        }
        when(jdbc.rows.getDouble(anyString())).thenThrow(new SQLException("optional coordinates absent"));
        User user = users.findByUsername("legacy");
        assertEquals("legacy", user.getUsername());
        assertNull(user.getFullName()); assertNull(user.getPhone()); assertNull(user.getAddress());
        assertNull(user.getLatitude()); assertNull(user.getLongitude());
    }
}
