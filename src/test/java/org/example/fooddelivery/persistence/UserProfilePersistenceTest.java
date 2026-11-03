package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserProfilePersistenceTest {
    private static final String USERNAME = "profile-cache-owner";
    private UserRepository users;
    private User original;
    private Connection connection;
    private PreparedStatement update;
    private PreparedStatement insert;

    @BeforeEach void setUp() throws SQLException {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        users = UserRepository.createIsolated();
        User seed = new User(USERNAME, "original-fixture", Role.Customer,
                "Original name", "original-phone", 32.2250, 35.2600);
        seed.setAddress("Nablus");
        users.addUser(seed);
        original = users.findByUsername(USERNAME);

        connection = mock(Connection.class);
        update = mock(PreparedStatement.class);
        insert = mock(PreparedStatement.class);
        when(connection.prepareStatement(startsWith("UPDATE users"))).thenReturn(update);
        when(connection.prepareStatement(startsWith("INSERT INTO users"))).thenReturn(insert);
        when(connection.getAutoCommit()).thenReturn(false);
        DatabaseConnection.setConnectionSupplier(() -> connection);
    }

    @AfterEach void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    private User draft(String password) {
        User user = new User(" " + USERNAME + " ", password, Role.Customer,
                "Edited name", "edited-phone", 32.2265, 35.2320);
        user.setAddress("Rafidia, Nablus");
        return user;
    }

    private User cached() {
        DatabaseConnection.setConnectionSupplier(null);
        try {
            return users.findByUsername(USERNAME);
        } finally {
            DatabaseConnection.setConnectionSupplier(() -> connection);
        }
    }

    private void assertProfile(User expected, User actual) {
        assertNotNull(actual);
        assertAll(
                () -> assertEquals(expected.getUsername(), actual.getUsername()),
                () -> assertEquals(expected.getPassword(), actual.getPassword()),
                () -> assertEquals(expected.getRole(), actual.getRole()),
                () -> assertEquals(expected.getFullName(), actual.getFullName()),
                () -> assertEquals(expected.getPhone(), actual.getPhone()),
                () -> assertEquals(expected.getAddress(), actual.getAddress()),
                () -> assertEquals(expected.getLatitude(), actual.getLatitude()),
                () -> assertEquals(expected.getLongitude(), actual.getLongitude()));
    }

    @Test void testZeroRowUpdateWithoutPasswordFailsWithoutInsertOrCacheMutation() throws Exception {
        for (String password : Arrays.asList(null, "")) {
            
            when(update.executeUpdate()).thenReturn(0);
            User edited = draft(password);
            
            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> users.updateUser(edited));
            
            assertTrue(failure.getMessage().contains("not saved"));
            assertProfile(original, cached());
            verify(connection, never()).prepareStatement(startsWith("INSERT"));
            verifyNoInteractions(insert);
            verify(connection, never()).commit();
        }
    }

    @Test void testSuccessfulUpdateCachesOnlyAfterWriteAndRequiredCommit() throws Exception {
        for (boolean autoCommit : new boolean[]{false, true}) {
            
            when(connection.getAutoCommit()).thenReturn(autoCommit);
            User before = cached();
            User edited = draft(null); 
            doAnswer(call -> { assertProfile(before, cached()); return 1; }).when(update).executeUpdate();
            doAnswer(call -> { assertProfile(before, cached()); return null; }).when(connection).commit();
            clearInvocations(connection, update, insert);
            
            users.updateUser(edited);
            
            User stored = cached();
            assertProfile(edited, stored);
            assertNotSame(edited, stored);
            verify(connection).prepareStatement(argThat(sql -> sql.startsWith("UPDATE users SET") && !sql.contains("password")));
            verify(update).setString(6, USERNAME);
            verifyNoInteractions(insert);
            if (autoCommit) verify(connection, never()).commit();
            else verify(connection).commit();
        }
    }

    @Test void testPermittedFallbackInsertCachesOnlyAfterSuccessfulWriteAndCommit() throws Exception {
        
        for (String password : new String[]{"supplied-fixture", " "}) {
            
            User before = cached();
            User edited = draft(password);
            doAnswer(call -> { assertProfile(before, cached()); return 0; }).when(update).executeUpdate();
            doAnswer(call -> { assertProfile(before, cached()); return 1; }).when(insert).executeUpdate();
            doAnswer(call -> { assertProfile(before, cached()); return null; }).when(connection).commit();
            clearInvocations(connection, update, insert);
            
            users.updateUser(edited);
            
            assertProfile(edited, cached());
            verify(insert).setString(2, password);
            var transaction = inOrder(update, insert, connection);
            transaction.verify(update).executeUpdate();
            transaction.verify(insert).executeUpdate();
            transaction.verify(connection).commit();
        }
    }

    @Test void testFallbackInsertSqlFailurePreservesOriginalCacheAndCause() throws Exception {
        
        when(update.executeUpdate()).thenReturn(0);
        SQLException problem = new SQLException("simulated fallback insert failure");
        when(insert.executeUpdate()).thenThrow(problem);
        
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> users.updateUser(draft("supplied-fixture")));
        
        assertSame(problem, failure.getCause());
        assertProfile(original, cached());
        verify(update).executeUpdate();
        verify(insert).executeUpdate();
        verify(connection, never()).commit();
    }

    @Test void testZeroRowFallbackInsertCannotReportSuccessOrChangeCache() throws Exception {
        
        when(update.executeUpdate()).thenReturn(0);
        when(insert.executeUpdate()).thenReturn(0);
        
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> users.updateUser(draft("supplied-fixture")));
        
        assertTrue(failure.getMessage().contains("not saved"));
        assertProfile(original, cached());
        verify(insert).executeUpdate();
        verify(connection, never()).commit();
    }

    @Test void testUpdateSqlFailurePreservesOriginalCacheAndDoesNotInsert() throws Exception {
        
        SQLException problem = new SQLException("simulated update failure");
        when(update.executeUpdate()).thenThrow(problem);
        
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> users.updateUser(draft("supplied-fixture")));
        
        assertSame(problem, failure.getCause());
        assertProfile(original, cached());
        verifyNoInteractions(insert);
        verify(connection, never()).commit();
    }

    @Test void testCommitFailureCannotReplaceCacheAfterUpdateOrFallbackInsert() throws Exception {
        for (boolean fallback : new boolean[]{false, true}) {
            
            when(update.executeUpdate()).thenReturn(fallback ? 0 : 1);
            when(insert.executeUpdate()).thenReturn(1);
            SQLException problem = new SQLException("simulated commit failure");
            doThrow(problem).when(connection).commit();
            
            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> users.updateUser(draft("supplied-fixture")));
            
            assertSame(problem, failure.getCause());
            assertProfile(original, cached());
        }
    }
}
