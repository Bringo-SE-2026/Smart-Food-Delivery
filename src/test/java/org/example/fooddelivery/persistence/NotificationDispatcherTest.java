package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.*;
import org.example.fooddelivery.service.observer.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationDispatcherTest {
    private static final Instant START = Instant.parse("2026-11-01T08:00:00Z");
    private MutableClock clock;
    private NotificationOutbox outbox;
    private NotificationRepository inbox;
    private int nextId = 100;

    private static class MutableClock extends Clock {
        private volatile Instant now = START;
        void advance(long seconds) { now = now.plusSeconds(seconds); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @BeforeEach
    void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        NotificationRepository.resetSharedStorage();
        clock = new MutableClock();
        outbox = new NotificationOutbox(clock, () -> false);
        inbox = spy(new NotificationRepository(true));
    }

    @AfterEach
    void cleanup() {
        DatabaseConnection.resetConnectionState();
        NotificationRepository.resetSharedStorage();
    }

    private DurableOrderObserver capturingObserver(NotificationRepository target) {
        return order -> target.publish("customer:outboxcustomer", order.getOrderID(), "PENDING/none",
                "Order #" + order.getOrderID() + " is now PENDING.");
    }

    private Order create(int kind) {
        User customer = new User("OutboxCustomer", "pass", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Kitchen", true);
        Order order = switch (kind) {
            case 0 -> new StandardOrder(nextId++, customer, restaurant, List.of(), 20, 3, "Nablus");
            case 1 -> new ExpressOrder(nextId++, customer, restaurant, List.of(), 20, 3, "Nablus");
            default -> new ScheduledOrder(nextId++, customer, restaurant, List.of(), 20, 3, "Nablus",
                    LocalDateTime.now().plusDays(1));
        };
        outbox.committedInMemory(outbox.prepare(order, List.of(capturingObserver(inbox))));
        return order;
    }

    private List<Notification> messages() { return inbox.findForRecipient("customer:outboxcustomer"); }

    private class DispatchJdbc {
        final Connection conn = mock(Connection.class);
        final PreparedStatement select = mock(PreparedStatement.class), insert = mock(PreparedStatement.class);
        final PreparedStatement ack = mock(PreparedStatement.class), retry = mock(PreparedStatement.class);
        final ResultSet rows = mock(ResultSet.class);
        final Savepoint savepoint = mock(Savepoint.class);
        final NotificationOutbox databaseOutbox = new NotificationOutbox(clock, () -> true);
        DispatchJdbc() throws Exception {
            when(conn.getAutoCommit()).thenReturn(true);
            when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
                String sql = inv.getArgument(0);
                if (sql.startsWith("SELECT")) return select;
                if (sql.startsWith("INSERT INTO notifications")) return insert;
                if (sql.startsWith("DELETE")) return ack;
                if (sql.startsWith("UPDATE notification_outbox")) return retry;
                throw new AssertionError("Unexpected SQL: " + sql);
            });
            when(conn.setSavepoint()).thenReturn(savepoint);
            when(select.executeQuery()).thenReturn(rows);
            when(rows.getString(1)).thenReturn("customer:outboxcustomer/100/PENDING/none");
            when(rows.getString(2)).thenReturn("customer:outboxcustomer");
            when(rows.getInt(3)).thenReturn(100);
            when(rows.getString(4)).thenReturn("Order #100 is now PENDING.");
            when(rows.getTimestamp(5)).thenReturn(Timestamp.from(START));
            when(insert.executeUpdate()).thenReturn(1);
            when(ack.executeUpdate()).thenReturn(1);
            rewind();
            DatabaseConnection.setConnectionSupplier(() -> conn);
        }
        void rewind() throws Exception { when(rows.next()).thenReturn(true, false); }
    }

    @Test void insertionBeforeAcknowledgementFailureAndRepeatedDispatchPreserveReadStateAndTimestamp() {
        AtomicBoolean crash = new AtomicBoolean(true);
        doAnswer(inv -> {
            inv.callRealMethod();
            if (crash.getAndSet(false)) {
                Notification n = inv.getArgument(0);
                inbox.markRead(n.recipient(), List.of(n.id()));
                throw new IllegalStateException("Crash after inbox insert, before acknowledgement");
            }
            return null;
        }).when(inbox).deliverInMemory(any());
        Order order = create(0);
        assertEquals(1, messages().size());
        assertTrue(messages().get(0).read());
        assertEquals(1, outbox.pendingMemoryCount());
        clock.advance(1);
        assertEquals(1, outbox.dispatchBatch(32));
        assertEquals(0, outbox.pendingMemoryCount());
        clock.advance(100);
        outbox.committedInMemory(outbox.prepare(order, List.of(capturingObserver(inbox))));
        assertEquals(1, messages().size());
        assertTrue(messages().get(0).read());
        assertEquals(START, messages().get(0).createdAt());
    }

    @Test
    void testFailedDispatchUsesIncreasingClockControlledBackoff() throws Exception {
        // Arrange
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);

        // Act and assert
        assertEquals(0, outbox.dispatchBatch(4));
        clock.advance(1);
        assertEquals(1, outbox.dispatchBatch(4));
        clock.advance(1);
        assertEquals(0, outbox.dispatchBatch(4), "Second failure must wait two seconds");
        clock.advance(1);
        assertEquals(1, outbox.dispatchBatch(4));
        verify(inbox, times(3)).deliverInMemory(any());
    }

    @Test
    void testConcurrentDispatchWorkersRespectBatchBoundsAndDrainRemainder() throws Exception {
        // Arrange
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);
        for (int i = 0; i < 9; i++) create(i % 3);
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(60);

        // Act and assert
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            var results = workers.invokeAll(List.<Callable<Integer>>of(
                    () -> outbox.dispatchBatch(4), () -> outbox.dispatchBatch(4)));
            assertEquals(8, results.get(0).get(5, TimeUnit.SECONDS) + results.get(1).get(5, TimeUnit.SECONDS));
        } finally { workers.shutdownNow(); }
        assertEquals(8, messages().size());
        assertEquals(2, outbox.pendingMemoryCount());
        assertEquals(2, outbox.dispatchBatch(4));
        assertEquals(10, messages().size());
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test
    void testDispatcherRejectsNonpositiveBatchSize() throws Exception {
        // Arrange


        // Act and assert
        assertThrows(IllegalArgumentException.class, () -> outbox.dispatchBatch(0));
        assertThrows(IllegalArgumentException.class, () -> outbox.dispatchBatch(1001));
    }

    @Test void controlledBackendTickDeliversAfterRecoveryWithoutAnotherOrderActionOrInboxRead() {
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> future = mock(ScheduledFuture.class);
        doReturn(future).when(scheduler).scheduleWithFixedDelay(any(Runnable.class), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        NotificationDispatcher worker = new NotificationDispatcher(outbox, scheduler, 2);
        worker.start();
        ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleWithFixedDelay(tick.capture(), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(1);
        tick.getValue().run();
        assertEquals(0, outbox.pendingMemoryCount());
        assertEquals(1, messages().size());
        worker.close();
        verify(future).cancel(false);
        verify(scheduler).shutdown();
    }

    @Test
    void testIsolatedMemoryOutboxCanBeClearedWithoutSharingPendingWork() {
        // Arrange
        NotificationOutbox another = new NotificationOutbox(clock, () -> false);
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);

        // Act and assert
        assertEquals(1, outbox.pendingMemoryCount());
        assertEquals(0, another.pendingMemoryCount());
        outbox.clearMemory();
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test void mockedJdbcWorkerRecoversPendingIntentWithoutAnotherOrderActionOrInboxRead() throws Exception {
        DispatchJdbc jdbc = new DispatchJdbc();
        when(jdbc.insert.executeUpdate()).thenThrow(new SQLException("Transient failure")).thenReturn(1);
        AtomicInteger delivered = new AtomicInteger();
        Runnable stop = NotificationRepository.shared().subscribe("customer:outboxcustomer", delivered::incrementAndGet);
        try {
            jdbc.databaseOutbox.dispatchBatch(4);
            verify(jdbc.conn).rollback(jdbc.savepoint);
            verify(jdbc.ack, never()).executeUpdate();
            verify(jdbc.retry).setTimestamp(1, Timestamp.from(START.plusSeconds(1)));
            assertEquals(0, delivered.get());
            clock.advance(1);
            jdbc.rewind();
            jdbc.databaseOutbox.dispatchBatch(4);
            assertEquals(1, delivered.get());
            verify(jdbc.insert, times(2)).setTimestamp(5, Timestamp.from(START));
            verify(jdbc.conn, times(2)).commit();
            verify(jdbc.conn, times(2)).prepareStatement(contains("LIMIT ? FOR UPDATE SKIP LOCKED"));
            verify(jdbc.select, times(2)).setInt(2, 4);
            InOrder transaction = inOrder(jdbc.insert, jdbc.ack, jdbc.conn);
            transaction.verify(jdbc.insert, times(2)).executeUpdate();
            transaction.verify(jdbc.ack).executeUpdate();
            transaction.verify(jdbc.conn).commit();
        } finally { stop.run(); }
    }

    @Test void mockedJdbcFreshDispatcherCanLoadPreviouslyCommittedWorkWithoutAnOrderReference() throws Exception {
        DispatchJdbc jdbc = new DispatchJdbc();
        NotificationOutbox restarted = new NotificationOutbox(clock, () -> true);
        assertEquals(1, restarted.dispatchBatch(1));
        verify(jdbc.insert).setString(4, "Order #100 is now PENDING.");
        verify(jdbc.insert).setTimestamp(5, Timestamp.from(START));
        verify(jdbc.ack).executeUpdate();
        verify(jdbc.conn).commit();
    }

    @Test void mockedJdbcAckFailureRetriesIdempotentInsertWithoutAnyReadStateUpdate() throws Exception {
        DispatchJdbc jdbc = new DispatchJdbc();
        when(jdbc.ack.executeUpdate()).thenThrow(new SQLException("Acknowledgement failed")).thenReturn(1);
        jdbc.databaseOutbox.dispatchBatch(1);
        verify(jdbc.conn).rollback(jdbc.savepoint);
        verify(jdbc.retry).executeUpdate();
        clock.advance(1);
        jdbc.rewind();
        when(jdbc.insert.executeUpdate()).thenReturn(0); // Existing inbox row, e.g. uncertain earlier commit.
        jdbc.databaseOutbox.dispatchBatch(1);
        verify(jdbc.conn, times(2)).prepareStatement(contains("ON CONFLICT (notification_id) DO NOTHING"));
        verify(jdbc.conn, never()).prepareStatement(startsWith("UPDATE notifications"));
        verify(jdbc.ack, times(2)).executeUpdate();
    }

    @Test void dispatcherUsesControlledSchedulerSurvivesTickFailureAndStopsDeterministically() {
        NotificationOutbox store = mock(NotificationOutbox.class);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        ScheduledFuture<?> future = mock(ScheduledFuture.class);
        doReturn(future).when(scheduler).scheduleWithFixedDelay(any(Runnable.class), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        NotificationDispatcher worker = new NotificationDispatcher(store, scheduler, 2);
        verifyNoInteractions(store, scheduler);
        worker.start();
        worker.start();
        ArgumentCaptor<Runnable> tick = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).scheduleWithFixedDelay(tick.capture(), eq(0L), eq(1L), eq(TimeUnit.SECONDS));
        when(store.dispatchBatch(2)).thenThrow(new IllegalStateException("Offline")).thenReturn(0);
        assertDoesNotThrow(() -> tick.getValue().run());
        assertDoesNotThrow(() -> tick.getValue().run());
        verify(store, times(2)).dispatchBatch(2);
        worker.close();
        worker.close();
        tick.getValue().run();
        verify(store, times(2)).dispatchBatch(2);
        verify(future).cancel(false);
        verify(scheduler).shutdown();
        assertThrows(IllegalStateException.class, worker::start);
    }

    @Test
    void testInboxTransactionCommitFailureDoesNotSignalDeliveryAndRetainsRetryableWork() throws Exception {
        // Arrange
        DispatchJdbc jdbc = new DispatchJdbc();
        doThrow(new SQLException("Commit unavailable")).doNothing().when(jdbc.conn).commit();
        AtomicInteger delivered = new AtomicInteger();
        Runnable unsubscribe = NotificationRepository.shared().subscribe("customer:outboxcustomer", delivered::incrementAndGet);
        try {
            // Act and assert
            assertThrows(IllegalStateException.class, () -> jdbc.databaseOutbox.dispatchBatch(1));
            verify(jdbc.conn).rollback();
            verify(jdbc.conn, never()).setAutoCommit(true);
            assertEquals(0, delivered.get());
            jdbc.rewind();
            assertEquals(1, jdbc.databaseOutbox.dispatchBatch(1));
            assertEquals(1, delivered.get());
            verify(jdbc.insert, times(2)).setTimestamp(5, Timestamp.from(START));
        } finally { unsubscribe.run(); }
    }
}
