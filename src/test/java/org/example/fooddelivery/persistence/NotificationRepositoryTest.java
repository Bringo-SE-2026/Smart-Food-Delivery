package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Notification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.sql.*;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationRepositoryTest {
    private NotificationRepository inbox;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        NotificationRepository.resetSharedStorage();
        inbox = new NotificationRepository(true);
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        NotificationRepository.resetSharedStorage();
    }

    private List<Notification> messages() { return inbox.findForRecipient("customer:nana"); }

    @Test
    void jdbcWritesDeduplicateAndScopeReadUpdatesToRecipient() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeUpdate()).thenReturn(1, 0);
        DatabaseConnection.setConnectionSupplier(() -> connection);
        NotificationRepository repository = new NotificationRepository(false);
        AtomicInteger changed = new AtomicInteger();
        repository.subscribe("customer:nana", changed::incrementAndGet);
        repository.publish("customer:nana", 71, "PENDING", "Placed");
        repository.publish("customer:nana", 71, "PENDING", "Placed");
        assertEquals(1, changed.get());
        verify(connection, times(2)).prepareStatement(contains("ON CONFLICT (notification_id) DO NOTHING"));
        repository.markRead("customer:nana", List.of("id"));
        verify(connection).prepareStatement(contains("WHERE recipient = ? AND notification_id = ?"));
        verify(statement).setString(1, "customer:nana");
        verify(statement).setString(2, "id");
        verify(statement).executeBatch();
    }

    @Test
    void jdbcLoadsExistingInboxWithReadState() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        ResultSet rows = mock(ResultSet.class);
        when(statement.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true, false);
        when(rows.getString(1)).thenReturn("id");
        when(rows.getString(2)).thenReturn("customer:nana");
        when(rows.getInt(3)).thenReturn(71);
        when(rows.getString(4)).thenReturn("Delivered");
        when(rows.getTimestamp(5)).thenReturn(Timestamp.from(Instant.parse("2026-10-31T08:00:00Z")));
        when(rows.getBoolean(6)).thenReturn(true);
        DatabaseConnection.setConnectionSupplier(() -> connection);
        List<Notification> messages = new NotificationRepository(false).findForRecipient("customer:nana");
        assertEquals(1, messages.size());
        assertTrue(messages.get(0).read());
        verify(statement).setString(1, "customer:nana");
    }

}
