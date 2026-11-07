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
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);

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
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);
        for (int i = 0; i < 9; i++) create(i % 3);
        doCallRealMethod().when(inbox).deliverInMemory(any());
        clock.advance(60);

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
        NotificationOutbox another = new NotificationOutbox(clock, () -> false);
        doThrow(new IllegalStateException("Offline")).when(inbox).deliverInMemory(any());
        create(0);

        assertEquals(1, outbox.pendingMemoryCount());
        assertEquals(0, another.pendingMemoryCount());
        outbox.clearMemory();
        assertEquals(0, outbox.pendingMemoryCount());
    }

    @Test
    void testInboxTransactionCommitFailureDoesNotSignalDeliveryAndRetainsRetryableWork() throws Exception {
        DispatchJdbc jdbc = new DispatchJdbc();
        doThrow(new SQLException("Commit unavailable")).doNothing().when(jdbc.conn).commit();
        AtomicInteger delivered = new AtomicInteger();
        Runnable unsubscribe = NotificationRepository.shared().subscribe("customer:outboxcustomer", delivered::incrementAndGet);
        try {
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
