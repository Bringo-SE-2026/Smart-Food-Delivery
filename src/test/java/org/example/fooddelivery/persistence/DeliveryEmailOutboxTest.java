package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.service.DeliveryMailSender;
import org.example.fooddelivery.service.OrderService;
import org.example.fooddelivery.service.observer.CustomerNotifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeliveryEmailOutboxTest {
    private static final String RECIPIENT = "customer@example.com";
    private static final String KEY = "order-delivered/71";
    private static final String SUBJECT = "Your BRINGO order #71 has been delivered";
    private static final String BODY = "Hi Sam, your order #71 from Kitchen has been delivered. Thank you for ordering with BRINGO!";

    private final Clock clock = mock(Clock.class);
    private final Instant now = Instant.parse("2026-11-07T16:00:00Z");
    private final DeliveryMailSender sender = mock(DeliveryMailSender.class);
    private final NotificationRepository inbox = new NotificationRepository(true);

    @AfterEach
    void resetDatabase() {
        DatabaseConnection.resetConnectionState();
    }

    private Order installOrder(OrderRepository orders, String username) {
        return installOrder(orders, username, null, OrderStatus.OUT_FOR_DELIVERY);
    }

    private Order installOrder(OrderRepository orders, String username, Driver driver, OrderStatus status) {
        User customer = new User(username, "", Role.Customer);
        customer.setFullName("Sam");
        Restaurant restaurant = new Restaurant(7, "Kitchen", true);
        Order order = StandardOrder.restoreFromDatabase(71, customer, restaurant, List.of(), 20, 2,
                "Nablus", driver, 23, true, status);
        orders.insertOrder(order);
        orders.addNotificationObserver(new CustomerNotifier(inbox));
        return order;
    }

    @Test
    void testCompletedDeliverySendsTheCapturedCustomerEmailOnlyFromTheWorker() {
        when(clock.instant()).thenReturn(now);
        NotificationOutbox outbox = new NotificationOutbox(clock, () -> false, sender);
        OrderRepository orders = new OrderRepository(false, outbox);
        Order order = installOrder(orders, RECIPIENT);
        OrderService service = new OrderService(orders);

        service.updateOrderStatus(71, OrderStatus.DELIVERED);
        verifyNoInteractions(sender);
        order.getCustomer().setFullName("Changed");
        order.getRestaurant().setName("Changed");
        outbox.dispatchDeliveryEmail();

        verify(sender).send(KEY, RECIPIENT, SUBJECT, BODY);
        assertEquals(1, inbox.findForRecipient(NotificationRepository.customerRecipient(RECIPIENT)).size());
    }

    @Test
    void testLegacyUsernameStillGetsTheInAppDeliveryNotification() {
        assertInAppOnly("legacy");
    }

    @Test
    void testMalformedEmailStillGetsTheInAppDeliveryNotification() {
        assertInAppOnly("customer@@example.com");
    }

    private void assertInAppOnly(String username) {
        when(clock.instant()).thenReturn(now);
        NotificationOutbox outbox = new NotificationOutbox(clock, () -> false, sender);
        OrderRepository orders = new OrderRepository(false, outbox);
        installOrder(orders, username);

        new OrderService(orders).updateOrderStatus(71, OrderStatus.DELIVERED);
        outbox.dispatchDeliveryEmail();

        assertEquals(1, inbox.findForRecipient(NotificationRepository.customerRecipient(username)).size());
        verifyNoInteractions(sender);
    }

    @Test
    void testRepeatedDeliveryTransitionDoesNotSendAnotherEmail() {
        when(clock.instant()).thenReturn(now);
        NotificationOutbox outbox = new NotificationOutbox(clock, () -> false, sender);
        OrderRepository orders = new OrderRepository(false, outbox);
        Order order = installOrder(orders, RECIPIENT);
        OrderService service = new OrderService(orders);
        service.updateOrderStatus(71, OrderStatus.DELIVERED);
        outbox.dispatchDeliveryEmail();

        assertThrows(IllegalStateException.class, () -> service.updateOrderStatus(71, OrderStatus.DELIVERED));
        outbox.dispatchDeliveryEmail();

        assertEquals(OrderStatus.DELIVERED, order.getOrderStatus());

        verify(sender).send(KEY, RECIPIENT, SUBJECT, BODY);
        assertEquals(1, inbox.findForRecipient(NotificationRepository.customerRecipient(RECIPIENT)).size());
    }

    @Test
    void testRestoredDeliveredOrderDoesNotQueueAnEmailWhenSaved() {
        when(clock.instant()).thenReturn(now);
        NotificationOutbox outbox = new NotificationOutbox(clock, () -> false, sender);
        OrderRepository orders = new OrderRepository(false, outbox);
        Order historical = installOrder(orders, RECIPIENT, null, OrderStatus.DELIVERED);

        orders.saveOrder(historical);
        outbox.dispatchDeliveryEmail();

        assertEquals(OrderStatus.DELIVERED, orders.findById(71).getOrderStatus());
        verifyNoInteractions(sender);
    }

    @Test
    void testEmailRetryKeepsTheSameKeyAndDoesNotTouchTheReadInboxRecord() {
        when(clock.instant()).thenReturn(now);
        doThrow(new IllegalStateException("temporarily offline")).doNothing()
                .when(sender).send(KEY, RECIPIENT, SUBJECT, BODY);
        NotificationOutbox outbox = new NotificationOutbox(clock, () -> false, sender);
        OrderRepository orders = new OrderRepository(false, outbox);
        installOrder(orders, RECIPIENT);
        new OrderService(orders).updateOrderStatus(71, OrderStatus.DELIVERED);
        String recipient = NotificationRepository.customerRecipient(RECIPIENT);
        String id = inbox.findForRecipient(recipient).getFirst().id();
        inbox.markRead(recipient, List.of(id));

        outbox.dispatchDeliveryEmail();
        outbox.dispatchDeliveryEmail();
        verify(sender).send(KEY, RECIPIENT, SUBJECT, BODY);
        when(clock.instant()).thenReturn(now.plusSeconds(1));
        outbox.dispatchDeliveryEmail();

        verify(sender, times(2)).send(KEY, RECIPIENT, SUBJECT, BODY);
        List<Notification> messages = inbox.findForRecipient(recipient);
        assertEquals(List.of(id), messages.stream().map(Notification::id).toList());
        assertTrue(messages.getFirst().read());
    }

    @Test
    void testFailedCommitRollsBackDeliveryAndBothOutboxWritesTogether() throws SQLException {
        when(clock.instant()).thenReturn(now);
        NotificationOutbox outbox = new NotificationOutbox(clock, () -> true, sender);
        OrderRepository orders = new OrderRepository(false, outbox);
        DriverRepository drivers = new DriverRepository(false);
        Driver driver = new CarDriver(71, "Driver", 2, 4, 5);
        driver.setAvailable(false);
        drivers.saveDriver(driver);
        Order order = installOrder(orders, RECIPIENT, driver, OrderStatus.OUT_FOR_DELIVERY);
        Connection connection = mock(Connection.class);
        PreparedStatement driverWrite = mock(PreparedStatement.class);
        PreparedStatement email = mock(PreparedStatement.class);
        PreparedStatement orderWrite = mock(PreparedStatement.class);
        PreparedStatement notification = mock(PreparedStatement.class);
        when(connection.prepareStatement(startsWith("INSERT INTO drivers"))).thenReturn(driverWrite);
        when(connection.prepareStatement(contains("INSERT INTO delivery_email_outbox"))).thenReturn(email);
        when(driverWrite.executeUpdate()).thenReturn(1);
        when(connection.prepareStatement(startsWith("INSERT INTO orders"))).thenReturn(orderWrite);
        when(connection.prepareStatement(startsWith("INSERT INTO notification_outbox"))).thenReturn(notification);
        when(orderWrite.executeUpdate()).thenReturn(1);
        SQLException commitFailure = new SQLException("commit failed");
        doThrow(commitFailure).when(connection).commit();
        DatabaseConnection.setConnectionSupplier(() -> connection);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new OrderService(orders, drivers).updateOrderStatus(71, OrderStatus.DELIVERED));

        assertSame(commitFailure, failure.getCause());
        var transaction = inOrder(connection, driverWrite, email, orderWrite, notification);
        transaction.verify(connection).setAutoCommit(false);
        transaction.verify(driverWrite).executeUpdate();
        transaction.verify(email).executeUpdate();
        verify(email).setString(3, RECIPIENT);
        verify(email).setString(4, SUBJECT);
        verify(email).setString(5, BODY);
        transaction.verify(orderWrite).executeUpdate();
        transaction.verify(notification).executeUpdate();
        transaction.verify(connection).commit();
        transaction.verify(connection).rollback();
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getOrderStatus());
        assertFalse(drivers.findById(71).isAvailable());
        assertFalse(order.getDriver().isAvailable());
        assertTrue(inbox.findForRecipient(NotificationRepository.customerRecipient(RECIPIENT)).isEmpty());
        verifyNoInteractions(sender);
    }

    @Test
    void testDatabaseAcknowledgementFailureRetriesWithTheSameProviderKey() throws SQLException {
        when(clock.instant()).thenReturn(now);
        DeliveryEmailOutbox outbox = new DeliveryEmailOutbox(clock, sender);
        Connection connection = mock(Connection.class);
        PreparedStatement select = mock(PreparedStatement.class);
        PreparedStatement acknowledge = mock(PreparedStatement.class);
        ResultSet row = mock(ResultSet.class);
        when(connection.prepareStatement(contains("FOR UPDATE SKIP LOCKED"))).thenReturn(select);
        when(connection.prepareStatement(startsWith("UPDATE delivery_email_outbox SET sent_at"))).thenReturn(acknowledge);
        when(select.executeQuery()).thenReturn(row);
        when(row.next()).thenReturn(true);
        when(row.getInt(1)).thenReturn(71);
        when(row.getString(2)).thenReturn(RECIPIENT);
        when(row.getString(3)).thenReturn(SUBJECT);
        when(row.getString(4)).thenReturn(BODY);
        when(row.getTimestamp(6)).thenReturn(Timestamp.from(now));
        when(acknowledge.executeUpdate()).thenThrow(new SQLException("ack failed")).thenReturn(1);
        DatabaseConnection.setConnectionSupplier(() -> connection);

        assertThrows(IllegalStateException.class, () -> outbox.dispatch(true));
        verify(connection).rollback();
        verify(connection, never()).commit();
        outbox.dispatch(true);

        verify(sender, times(2)).send(KEY, RECIPIENT, SUBJECT, BODY);
        verify(connection).commit();
    }
}
