package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.persistence.DatabaseConnection;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.presentation.UserErrorMessages;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;

class UserErrorMessageBoundaryTest {
    private static final String PRIVATE = "SELECT private_schema.private_table jdbc:synthetic password=SYNTHETIC_SECRET";
    private static final String GENERAL = "Could not complete this action. Please try again.";
    private static final String SAVE_DATABASE =
            "Could not save your changes because the data service is temporarily unavailable. Please try again.";

    @Test
    void testDirectSqlFailureUsesOperationSpecificSafeMessage() {
        SQLException failure = new SQLException(PRIVATE);

        String message = UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE);

        assertEquals(SAVE_DATABASE, message);
        assertEquals(PRIVATE, failure.getMessage());
        assertFalse(message.contains("private_schema"));
        assertFalse(message.contains("jdbc:"));
        assertFalse(message.contains("SYNTHETIC_SECRET"));
    }

    @Test
    void testSqlCauseOverridesAnOuterTrustedValidationMessage() {
        SQLException sql = new SQLException(PRIVATE);
        IllegalArgumentException failure = new IllegalArgumentException("Invalid delivery address.", sql);

        String message = UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE);

        assertEquals(SAVE_DATABASE, message);
        assertSame(sql, failure.getCause());
    }

    @Test
    void testAsyncWrappersPreserveTechnicalPrecedence() {
        SQLException sql = new SQLException(PRIVATE);
        Throwable failure = new CompletionException(new ExecutionException(sql));

        String message = UserErrorMessages.message(failure, UserErrorMessages.Operation.CHECKOUT);

        assertEquals("Could not place your order because the data service is temporarily unavailable. Please try again.",
                message);
        assertSame(sql, failure.getCause().getCause());
    }

    @Test
    void testUnexpectedCauseOverridesAnOuterTrustedMessage() {
        IOException cause = new IOException(PRIVATE);
        Throwable failure = new IllegalArgumentException("Invalid delivery address.", cause);

        String message = UserErrorMessages.message(failure);

        assertEquals(GENERAL, message);
        assertSame(cause, failure.getCause());
    }

    @Test
    void testRealDriverValidationRetainsItsBusinessMessageAndState() {
        Driver driver = new Driver(1, "Driver", 2, 3);

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> driver.setDistance(-1));

        assertEquals("Driver distance must be finite and non-negative.", UserErrorMessages.message(failure));
        assertEquals(2, driver.getDistance());
    }

    @Test
    void testWrappedUnavailableDriverMessageRemainsMeaningful() {
        Throwable failure = new CompletionException(new ExecutionException(
                new IllegalStateException("No eligible drivers available")));

        String message = UserErrorMessages.message(failure);

        assertEquals("No eligible drivers available", message);
    }

    @Test
    void testExceptionTypeAloneDoesNotMakeUntrustedTextSafe() {
        for (Throwable failure : Arrays.asList(new IllegalArgumentException(PRIVATE),
                new IllegalStateException(PRIVATE), new SecurityException(PRIVATE),
                new RuntimeException("No eligible drivers available"))) {

            String message = UserErrorMessages.message(failure);

            assertEquals(GENERAL, message);
        }
    }

    @Test
    void testNullBlankAndEmptyWrapperMessagesFailSafely() {
        for (Throwable failure : Arrays.asList(null, new IllegalArgumentException(),
                new IllegalStateException(" "), new RuntimeException(""),
                new CompletionException(null), new ExecutionException((Throwable) null))) {

            String message = UserErrorMessages.message(failure);

            assertEquals(GENERAL, message);
        }
        assertEquals(GENERAL, UserErrorMessages.message(null, null));
    }

    @Test
    void testCauseCycleTerminatesWithoutEchoingItsMessages() {
        IllegalStateException first = new IllegalStateException("No eligible drivers available");
        IllegalArgumentException second = new IllegalArgumentException("Invalid delivery address.");
        first.initCause(second);
        second.initCause(first);

        String message = UserErrorMessages.message(first);

        assertEquals(GENERAL, message);
        assertSame(second, first.getCause());
        assertSame(first, second.getCause());
    }

    @Test
    void testSuppressedSqlWinsOverABusinessMessage() {
        IllegalArgumentException failure = new IllegalArgumentException("Invalid delivery address.");
        SQLException sql = new SQLException(PRIVATE);
        failure.addSuppressed(sql);

        String message = UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE);

        assertEquals(SAVE_DATABASE, message);
        assertSame(sql, failure.getSuppressed()[0]);
    }

    @Test
    void testDynamicValidationDoesNotEchoUntrustedIdentifiers() {
        IllegalArgumentException failure =
                new IllegalArgumentException("Username '" + PRIVATE + "' is already registered.");

        String message = UserErrorMessages.message(failure);

        assertEquals("This username is already registered.", message);
        assertEquals("Username '" + PRIVATE + "' is already registered.", failure.getMessage());
    }

    @Test
    void testRealRepositorySqlFailureIsRedactedWithoutChangingItsCacheOrCause() {
        DatabaseConnection.resetConnectionState();
        try {
            DriverRepository repository = new DriverRepository(false);
            Driver original = repository.findById(1);
            String name = original.getDriverName();
            double distance = original.getDistance();
            double eta = original.getEtaMinutes();
            boolean available = original.isAvailable();
            SQLException sql = new SQLException(PRIVATE);
            DatabaseConnection.setConnectionSupplier(() -> { throw sql; });

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> repository.saveDriver(new Driver(1, "Replacement", 0, 0)));

            assertEquals(SAVE_DATABASE, UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE));
            assertSame(sql, failure.getCause());
            assertEquals("Could not save driver.", failure.getMessage());
            assertEquals(PRIVATE, sql.getMessage());
            assertSame(original, repository.findById(1));
            assertEquals(name, original.getDriverName());
            assertEquals(distance, original.getDistance());
            assertEquals(eta, original.getEtaMinutes());
            assertEquals(available, original.isAvailable());
        } finally {
            DatabaseConnection.resetConnectionState();
        }
    }

    @Test
    void testRealInvalidTransitionRetainsItsTrustedMessageAndOrderState() {
        Order order = new Order(100, null, null, null, 40, 3, "Nablus");

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> order.setOrderStatus(OrderStatus.READY));

        assertEquals("Invalid state transition from PENDING to READY", UserErrorMessages.message(failure));
        assertEquals(OrderStatus.PENDING, order.getOrderStatus());
        assertEquals(40, order.getTotalPrice());
        assertFalse(order.isPaid());
    }

    @Test
    void testKnownQuantityOverflowRetainsItsTrustedValidationMessage() {
        ArithmeticException cause = new ArithmeticException("integer overflow");
        IllegalArgumentException failure = new IllegalArgumentException("Order item quantity overflow.", cause);

        String message = UserErrorMessages.message(failure);

        assertEquals("Order item quantity overflow.", message);
        assertSame(cause, failure.getCause());
    }

    @Test
    void testUnexpectedArithmeticCauseOverridesTrustedValidationText() {
        ArithmeticException cause = new ArithmeticException(PRIVATE);
        IllegalArgumentException failure = new IllegalArgumentException("Invalid delivery address.", cause);

        String message = UserErrorMessages.message(failure);

        assertEquals(GENERAL, message);
        assertSame(cause, failure.getCause());
    }

    @Test
    void testUnreadableExceptionMessageFallsBackSafely() {
        IllegalStateException failure = new IllegalStateException() {
            @Override
            public String getMessage() { throw new IllegalStateException(PRIVATE); }
        };

        String message = UserErrorMessages.message(failure);

        assertEquals(GENERAL, message);
    }

    @Test
    void testUnreadableCauseFallsBackSafely() {
        IllegalArgumentException failure = new IllegalArgumentException("Invalid delivery address.") {
            @Override
            public synchronized Throwable getCause() { throw new IllegalStateException(PRIVATE); }
        };

        String message = UserErrorMessages.message(failure);

        assertEquals(GENERAL, message);
    }

    @Test
    void testDeepExceptionGraphUsesBoundedSafeFallback() {
        Throwable failure = new SQLException(PRIVATE);
        for (int depth = 0; depth < 100; depth++) {
            failure = new IllegalArgumentException("Invalid delivery address.", failure);
        }

        String message = UserErrorMessages.message(failure);

        assertEquals(GENERAL, message);
    }
}
