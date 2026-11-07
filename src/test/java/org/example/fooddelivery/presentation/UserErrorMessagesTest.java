package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLTransientConnectionException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserErrorMessagesTest {
    private static final String SECRET = "SELECT * FROM private_schema.private_orders; jdbc:postgresql://invalid.example/db?user=fake&password=SYNTHETIC_SECRET";
    private static final String GENERAL = "Could not complete this action. Please try again.";
    private static final String CHECKOUT = "Could not place your order. Please try again.";
    private static final String SAVE_DATABASE = "Could not save your changes because the data service is temporarily unavailable. Please try again.";
    private static final String CHECKOUT_DATABASE = "Could not place your order because the data service is temporarily unavailable. Please try again.";

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach void cleanup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    private void assertPrivateDetailsAbsent(String message) {
        assertNotNull(message);
        assertFalse(message.isBlank());
        for (String privateText : List.of("SELECT", "private_schema", "private_orders", "jdbc:",
                "invalid.example", "SYNTHETIC_SECRET", "SQLException", "java.lang", "at org.example")) {
            assertFalse(message.contains(privateText), "Private details must not be rendered: " + privateText);
        }
    }

    @Test void directSqlVariantsUseSafeOperationSpecificTextWithoutReadingTheirMessages() {
        for (SQLException sql : List.of(new SQLException(SECRET), new SQLTransientConnectionException(SECRET),
                new SQLIntegrityConstraintViolationException(SECRET))) {
            assertEquals(SAVE_DATABASE, UserErrorMessages.message(sql, UserErrorMessages.Operation.SAVE));
            assertEquals(CHECKOUT_DATABASE, UserErrorMessages.message(sql, UserErrorMessages.Operation.CHECKOUT));
            assertEquals("Could not sign in because the data service is temporarily unavailable. Please try again.",
                    UserErrorMessages.message(sql, UserErrorMessages.Operation.SIGN_IN));
            assertPrivateDetailsAbsent(UserErrorMessages.message(sql));
        }
    }

    @Test void sqlCauseWinsEvenBehindValidationAndMultipleAsyncWrappers() {
        SQLException sql = new SQLException(SECRET);
        IllegalArgumentException businessLooking = new IllegalArgumentException("Invalid delivery address.", sql);
        Throwable failure = new CompletionException(new ExecutionException(new InvocationTargetException(businessLooking)));
        assertEquals(CHECKOUT_DATABASE, UserErrorMessages.message(failure, UserErrorMessages.Operation.CHECKOUT));
        assertSame(sql, businessLooking.getCause());
        assertEquals(SECRET, sql.getMessage(), "Mapping must retain the original diagnostic exception");
        IllegalStateException driverLooking = new IllegalStateException("No eligible drivers available", sql);
        assertEquals(SAVE_DATABASE, UserErrorMessages.message(driverLooking, UserErrorMessages.Operation.SAVE));
    }

    @Test void technicalNonSqlCausesAlsoOverrideAnOuterApprovedValidationMessage() {
        Throwable failure = new IllegalArgumentException("Invalid delivery address.", new IOException(SECRET));
        assertEquals(CHECKOUT, UserErrorMessages.message(failure, UserErrorMessages.Operation.CHECKOUT));
        assertEquals(GENERAL, UserErrorMessages.message(new RuntimeException("No eligible drivers available")));
    }

    @Test void illegalArgumentAndIllegalStateTypesAloneAreNotTrusted() {
        for (Throwable failure : List.of(new IllegalArgumentException(SECRET), new IllegalStateException(SECRET),
                new SecurityException(SECRET), new NoSuchElementException(SECRET),
                new IllegalArgumentException("Invalid delivery address.\n" + SECRET),
                new RuntimeException("Unexpected failure: " + SECRET), new NullPointerException(SECRET))) {
            assertEquals(GENERAL, UserErrorMessages.message(failure));
            assertPrivateDetailsAbsent(UserErrorMessages.message(failure));
        }
        assertEquals(GENERAL, UserErrorMessages.message(new IllegalStateException("Positive int order IDs exhausted")));
    }

    @Test void realDriverAndInputValidationRemainMeaningfulAndDoNotChangeTheirState() {
        Driver driver = new Driver(1, "Driver", 2, 3);
        IllegalArgumentException negative = assertThrows(IllegalArgumentException.class, () -> driver.setDistance(-1));
        assertEquals("Driver distance must be finite and non-negative.", UserErrorMessages.message(negative));
        assertEquals(2, driver.getDistance());
        IllegalArgumentException blankName = assertThrows(IllegalArgumentException.class, () -> driver.setDriverName(" "));
        assertEquals("Driver name must not be blank.", UserErrorMessages.message(blankName));
        IllegalArgumentException emptyCredentials = assertThrows(IllegalArgumentException.class,
                () -> new AuthService(new UserRepository(false)).login("", ""));
        assertEquals("Username and password must not be empty", UserErrorMessages.message(emptyCredentials));
    }

    @Test void realUnavailableDriverIsNotMistakenForADatabaseFailureAndWrappedBusinessErrorsSurvive() {
        DriverRepository drivers = new DriverRepository(false);
        for (Driver driver : drivers.getAllDrivers()) driver.setAvailable(false);
        DeliveryService delivery = new DeliveryService(drivers, new NearestDriverStrategy());
        Order order = new Order(100, null, null, null, 40, 3, "Nablus");
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> delivery.selectEligibleDriver(order, new NearestDriverStrategy()));
        assertEquals("No eligible drivers available", UserErrorMessages.message(failure));
        assertEquals("No eligible drivers available",
                UserErrorMessages.message(new CompletionException(new ExecutionException(failure))));
    }

    @Test void realLifecycleAndPaidCancellationMessagesArePreserved() {
        Order order = new Order(100, null, null, null, 40, 3, "Nablus");
        IllegalArgumentException skipped = assertThrows(IllegalArgumentException.class,
                () -> order.setOrderStatus(OrderStatus.READY));
        assertEquals("Invalid state transition from PENDING to READY", UserErrorMessages.message(skipped));
        assertEquals(OrderStatus.PENDING, order.getOrderStatus());
        order.setOrderStatus(OrderStatus.CONFIRMED);
        IllegalStateException cancellation = assertThrows(IllegalStateException.class,
                () -> order.setOrderStatus(OrderStatus.CANCELLED));
        assertEquals("Cannot cancel order: Order is already in 'CONFIRMED' state.", UserErrorMessages.message(cancellation));
        Order paid = new Order(101, null, null, null, 40, 3, "Nablus");
        paid.setPaid(true);
        IllegalStateException paidCancellation = assertThrows(IllegalStateException.class,
                () -> paid.setOrderStatus(OrderStatus.CANCELLED));
        assertEquals("Cannot cancel order: Paid orders cannot be cancelled.", UserErrorMessages.message(paidCancellation));
    }

    @Test void realManualAvailabilityRejectionRetainsItsTrustedMessage() {
        OrderRepository orders = new OrderRepository(false);
        DriverRepository drivers = new DriverRepository(false);
        ManagerServices managers = new ManagerServices(new RestaurantRepository(false), orders, drivers, new UserRepository(false));
        managers.assignDriver(new User("manager", "pass", Role.Manger), 1, new NearestDriverStrategy());
        Driver busy = orders.findById(1).getDriver();
        Driver draft = DriverRepository.copyDriver(busy);
        draft.setAvailable(true);
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> managers.saveDriver(new User("manager", "pass", Role.Manger), draft));
        assertEquals("This driver is assigned to an active order and cannot be marked available.",
                UserErrorMessages.message(failure, UserErrorMessages.Operation.SAVE));
        assertFalse(drivers.findById(busy.getDriverID()).isAvailable());
    }

    @Test void realUnavailableQuotePreservesHelpfulLocationMessageButArbitraryQuoteTextIsNotTrusted() {
        RestaurantRepository restaurants = new RestaurantRepository(false);
        CustomerServices service = new CustomerServices(restaurants, new OrderRepository(false), new UserRepository(false), new DriverRepository(false));
        ShoppingCart cart = new ShoppingCart();
        Restaurant restaurant = restaurants.findById(1);
        cart.add(restaurant, restaurant.getMenu().get(0), 1);
        User user = new User("customer", "pass", Role.Customer);
        var unresolved = assertThrows(CustomerServices.QuoteUnavailableException.class,
                () -> service.quote(cart, user, "Standard", "Unknown street"));
        assertEquals(unresolved.getMessage(), UserErrorMessages.message(unresolved, UserErrorMessages.Operation.QUOTE));
        var blank = assertThrows(CustomerServices.QuoteUnavailableException.class,
                () -> service.quote(cart, user, "Standard", ""));
        assertEquals(blank.getMessage(), UserErrorMessages.message(blank, UserErrorMessages.Operation.QUOTE));
        assertEquals(GENERAL, UserErrorMessages.message(new CustomerServices.QuoteUnavailableException(SECRET)));
    }

    @Test void parameterizedBusinessMessagesDoNotEchoUntrustedNamesOrSubmissionIds() {
        MenuItem item = new MenuItem(1, SECRET, 20, false);
        Restaurant restaurant = new Restaurant(1, "Kitchen", true);
        restaurant.addMenuItem(item);
        IllegalArgumentException unavailable = assertThrows(IllegalArgumentException.class,
                () -> new OrderService(new OrderRepository(false)).createOrder(new User("customer", "pass", Role.Customer),
                        restaurant, List.of(new OrderItem(item, 1)), 3, "Nablus"));
        assertEquals("A cart item is currently unavailable. Please update your cart.", UserErrorMessages.message(unavailable));
        assertPrivateDetailsAbsent(UserErrorMessages.message(unavailable));
        assertEquals("This username is already registered.",
                UserErrorMessages.message(new IllegalArgumentException("Username '" + SECRET + "' is already registered.")));
        assertEquals("Checkout details changed. Please refresh your cart before trying again.",
                UserErrorMessages.message(new IllegalArgumentException("Submission ID '" + SECRET + "' cannot be reused with conflicting checkout details.")));
    }

    @Test void actualRepositorySqlWrapperKeepsItsCauseButThePresentationBoundaryRedactsIt() {
        SQLException sql = new SQLException(SECRET);
        DatabaseConnection.setConnectionSupplier(() -> { throw sql; });
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new DriverRepository(false).saveDriver(new Driver(10, "Driver", 0, 0)));
        assertSame(sql, failure.getCause());
        assertEquals("Could not save driver.", failure.getMessage());
        assertEquals(SAVE_DATABASE, ManagerPageController.errorMessage(failure, UserErrorMessages.Operation.SAVE));
        assertEquals(CHECKOUT_DATABASE, CustomerPageController.errorMessage(failure, UserErrorMessages.Operation.CHECKOUT));
        assertSame(sql, failure.getCause());
        assertEquals(SECRET, sql.getMessage());
    }

    @Test void realDuplicateRegistrationSqlCauseTakesPrecedenceOverIllegalArgumentBusinessWrapper() throws Exception {
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet empty = mock(ResultSet.class);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(empty);
        SQLException duplicate = new SQLException(SECRET, "23505");
        when(statement.executeUpdate()).thenThrow(duplicate);
        DatabaseConnection.setConnectionSupplier(() -> connection);
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new UserRepository(false).addUser(new User("new-user", "pass", Role.Customer)));
        assertSame(duplicate, failure.getCause());
        assertEquals("Could not create your account because the data service is temporarily unavailable. Please try again.",
                UserErrorMessages.message(failure, UserErrorMessages.Operation.REGISTER));
        assertPrivateDetailsAbsent(UserErrorMessages.message(failure, UserErrorMessages.Operation.REGISTER));
    }

    @Test void nullBlankAndWrapperOnlyFailuresUseNonemptySafeFallbacks() {
        for (Throwable failure : Arrays.asList(null, new IllegalArgumentException(), new IllegalStateException("  "),
                new RuntimeException(""), new CompletionException(null), new ExecutionException((Throwable) null))) {
            assertEquals(GENERAL, UserErrorMessages.message(failure));
            assertPrivateDetailsAbsent(UserErrorMessages.message(failure));
        }
        assertEquals(GENERAL, UserErrorMessages.message(null, null));
        assertEquals("Could not load this information. Please try again.",
                UserErrorMessages.message(new IllegalArgumentException(SECRET), UserErrorMessages.Operation.LOAD));
    }

    @Test void cyclesAndSuppressedSqlAreHandledWithoutLosingTechnicalPrecedence() {
        IllegalStateException first = new IllegalStateException("No eligible drivers available");
        IllegalArgumentException second = new IllegalArgumentException("Invalid delivery address.");
        first.initCause(second);
        second.initCause(first);
        assertTimeout(Duration.ofSeconds(1), () -> assertEquals(GENERAL, UserErrorMessages.message(first)));
        SQLException sql = new SQLException(SECRET);
        first.addSuppressed(sql);
        assertTimeout(Duration.ofSeconds(1), () -> assertEquals(SAVE_DATABASE,
                UserErrorMessages.message(first, UserErrorMessages.Operation.SAVE)));
        assertSame(second, first.getCause());
        assertSame(first, second.getCause());
        assertSame(sql, first.getSuppressed()[0]);
    }

    @Test void deepOrUnreadableExceptionGraphsFailClosed() {
        Throwable deep = new SQLException(SECRET);
        for (int i = 0; i < 1000; i++) deep = new IllegalArgumentException("Invalid delivery address.", deep);
        assertEquals(GENERAL, UserErrorMessages.message(deep));
        IllegalStateException unreadable = new IllegalStateException() {
            @Override public String getMessage() { throw new IllegalStateException(SECRET); }
        };
        assertEquals(GENERAL, UserErrorMessages.message(unreadable));
        IllegalArgumentException brokenCause = new IllegalArgumentException("Invalid delivery address.") {
            @Override public synchronized Throwable getCause() { throw new IllegalStateException(SECRET); }
        };
        assertEquals(GENERAL, UserErrorMessages.message(brokenCause));
    }

    @Test
    void testKnownQuantityOverflowKeepsApprovedBusinessMessage() {
        IllegalArgumentException overflow = new IllegalArgumentException("Order item quantity overflow.", new ArithmeticException("integer overflow"));

        assertEquals("Order item quantity overflow.", UserErrorMessages.message(overflow));
    }

    @Test
    void testUnexpectedArithmeticCauseOverridesOuterBusinessMessage() {
        assertEquals(GENERAL, UserErrorMessages.message(new IllegalArgumentException("Invalid delivery address.", new ArithmeticException(SECRET))));
    }
}