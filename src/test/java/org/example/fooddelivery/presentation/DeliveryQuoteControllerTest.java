package org.example.fooddelivery.presentation;

import javafx.scene.control.ComboBox;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.*;
import static org.mockito.Mockito.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.*;
import java.util.ArrayList;
import java.util.List;
import org.example.fooddelivery.service.CustomerServices;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryQuoteControllerTest {
    private final List<CustomerSession> sessions = new ArrayList<>();
    private final List<CartController> pages = new ArrayList<>();

    @BeforeAll static void startToolkit() throws Exception {
        CountDownLatch ready = new CountDownLatch(1);
        Platform.startup(() -> { Platform.setImplicitExit(false); ready.countDown(); });
        assertTrue(ready.await(10, TimeUnit.SECONDS), "JavaFX toolkit did not start");
    }

    @AfterAll static void stopToolkit() { Platform.exit(); }

    @BeforeEach void setup() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        NotificationRepository.resetSharedStorage();
    }

    @AfterEach
    void cleanup() throws Exception {
        fx(() -> {
            pages.forEach(CartController::dispose);
            sessions.forEach(CustomerSession::close);
            CustomerSession.closeActive();
            return null;
        });

        DatabaseConnection.resetConnectionState();
        NotificationRepository.resetSharedStorage();
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    private static Object field(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void field(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void invoke(Object target, String method) throws Exception {
        Method call = target.getClass().getDeclaredMethod(method);
        call.setAccessible(true);
        call.invoke(target);
    }

    private static void submitting(MenuController controller, boolean value) throws Exception {
        Method call = MenuController.class.getDeclaredMethod("setSubmitting", boolean.class);
        call.setAccessible(true);
        call.invoke(controller, value);
    }

    private static User user() {
        User user = new User("gui-quote", "pass", Role.Customer, "Customer", "059", 32.2211, 35.2544);
        user.setAddress("Nablus");
        return user;
    }

    private static Restaurant restaurant(double price) {
        Restaurant r = new Restaurant(1, "Kitchen", true, "Food", 32.2211, 35.2544);
        r.addMenuItem(new MenuItem(1, "Meal", price, true));
        return r;
    }

    private record CartView(
            CartController controller,
            CustomerSession session,
            CustomerServices services,
            Restaurant restaurant,
            Map<String, Object> controls) {

        Label label(String id) {
            return (Label) controls.get(id);
        }

        Button button() {
            return (Button) controls.get("placeOrderButton");
        }

        TextField address() {
            return (TextField) controls.get("addressField");
        }
    }

    private CartView cartView(double price) throws Exception {
        FXMLLoader loader = new FXMLLoader(
                getClass().getResource("/org/example/fooddelivery/Cart.fxml"));
        Parent root = loader.load();
        new Scene(root);

        CartController controller = loader.getController();

        CustomerServices services = spy(new CustomerServices(
                new RestaurantRepository(false),
                new OrderRepository(false),
                new UserRepository(false),
                new DriverRepository(false)));

        CustomerSession session = new CustomerSession(user(), services);
        Restaurant r = restaurant(price);
        session.cart().add(r, r.getMenu().get(0), 1);

        sessions.add(session);
        pages.add(controller);
        controller.setSession(session);

        return new CartView(
                controller, session, services, r, loader.getNamespace());
    }

    private record MenuView(MenuController controller, User user, Restaurant restaurant, Map<String, Object> controls) {
        Label label(String id) { return (Label) controls.get(id); }
        Button button() { return (Button) controls.get("btnPlaceOrder"); }
    }

    private MenuView menuView(double price) throws Exception {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/org/example/fooddelivery/RestaurantMenuDialog.fxml"));
        loader.load();
        MenuController controller = loader.getController();
        Restaurant r = restaurant(price);
        User user = user();
        field(controller, "currentRestaurant", r);
        field(controller, "currentUser", user);
        Map<MenuItem, Integer> cart = (Map<MenuItem, Integer>) field(controller, "cart");
        cart.put(r.getMenu().get(0), 1);
        invoke(controller, "refreshCartView");
        return new MenuView(controller, user, r, loader.getNamespace());
    }

    @Test void menuUsesSharedPricingAndRecoversOnlyObsoleteQuoteFeedback() throws Exception {
        fx(() -> {
            MenuView view = menuView(20);
            assertEquals("$20.00", view.label("lblSubtotal").getText());
            assertEquals("$0.75", view.label("lblDeliveryFee").getText());
            assertEquals("$20.75", view.label("lblTotal").getText());
            String warning = "Order #99 was saved. Open My Orders to view it.";
            view.label("lblCartError").setText(warning);
            view.user().setAddress("Unknown street");
            view.user().setLatitude(null);
            invoke(view.controller(), "refreshCartView");
            assertEquals("$20.00", view.label("lblSubtotal").getText());
            assertEquals("—", view.label("lblDeliveryFee").getText());
            assertEquals("—", view.label("lblTotal").getText());
            assertTrue(view.button().isDisabled());
            assertTrue(view.label("lblCartError").getText().contains("location"));
            view.user().setAddress("Nablus");
            view.user().setLatitude(32.2211);
            invoke(view.controller(), "refreshCartView");
            assertFalse(view.button().isDisabled());
            assertEquals("$20.75", view.label("lblTotal").getText());
            assertEquals(warning, view.label("lblCartError").getText());
            return null;
        });
    }

    @Test void menuRevalidatesSubmissionAndSubmittingFalseRatherThanTrustingStaleQuoteState() throws Exception {
        fx(() -> {
            MenuView view = menuView(20);
            submitting(view.controller(), true);
            assertTrue(view.button().isDisabled());
            view.user().setAddress("Unknown street");
            view.user().setLatitude(null);
            view.label("lblCartError").setText("Could not place your order. Please try again.");
            submitting(view.controller(), false);
            assertTrue(view.button().isDisabled());
            view.button().setDisable(false);
            view.button().fire();
            assertTrue(view.button().isDisabled());
            assertNull(field(view.controller(), "pendingSubmissionId"));
            assertNull(field(view.controller(), "pendingCheckoutSnapshot"));
            view.user().setAddress("Nablus");
            view.user().setLatitude(32.2211);
            submitting(view.controller(), false);
            assertFalse(view.button().isDisabled());
            view.restaurant().setLongitude(null);
            view.button().fire();
            assertTrue(view.button().isDisabled());
            assertEquals("—", view.label("lblTotal").getText());
            return null;
        });
    }

    @Test void menuKeepsMinimumEmptyAndAlreadyPlacedProtections() throws Exception {
        fx(() -> {
            MenuView view = menuView(5);
            assertTrue(view.button().isDisabled());
            view.button().setDisable(false);
            view.button().fire();
            assertNull(field(view.controller(), "pendingSubmissionId"));
            assertTrue(view.label("lblCartError").getText().contains("Minimum order"));
            Map<MenuItem, Integer> cart = (Map<MenuItem, Integer>) field(view.controller(), "cart");
            cart.put(view.restaurant().getMenu().get(0), 4);
            field(view.controller(), "orderPlaced", true);
            submitting(view.controller(), false);
            assertTrue(view.button().isDisabled());
            field(view.controller(), "orderPlaced", false);
            cart.clear();
            invoke(view.controller(), "refreshCartView");
            assertEquals("$0.00", view.label("lblTotal").getText());
            assertTrue(view.button().isDisabled());
            return null;
        });
    }

    @Test
    void cartShowsDashesDisablesAndRecoversWithoutErasingWarningOrCreatingSubmissionIds() throws Exception {
        fx(() -> {
            CartView view = cartView(20);

            assertEquals("$20.00", view.label("subtotalValue").getText());
            assertEquals("$0.75", view.label("deliveryValue").getText());
            assertEquals("$20.75", view.label("totalValue").getText());
            assertFalse(view.button().isDisabled());

            String warning = "Order #99 was placed successfully, but your default profile address could not be updated.";
            view.label("feedbackLabel").setText(warning);
            view.address().setText("Unknown Custom Street 42");

            assertEquals("$20.00", view.label("subtotalValue").getText());
            assertEquals("—", view.label("deliveryValue").getText());
            assertEquals("—", view.label("totalValue").getText());
            assertTrue(view.button().isDisabled());
            assertTrue(view.label("feedbackLabel").getText().contains("location"));
            assertTrue(view.label("feedbackLabel").getText().contains(warning));

            invoke(view.controller(), "render");
            invoke(view.controller(), "updateButton");
            assertTrue(view.button().isDisabled());

            view.address().setText("Nablus");

            assertFalse(view.button().isDisabled());
            assertEquals("$20.75", view.label("totalValue").getText());
            assertEquals(warning, view.label("feedbackLabel").getText());

            view.session().cart().setQuantity(1, 2);
            invoke(view.controller(), "render");

            assertEquals("$40.75", view.label("totalValue").getText());
            assertNull(view.session().cart().currentSubmissionId());
            return null;
        });
    }

    @Test
    void cartSubmissionRevalidatesLocationEvenIfButtonWasForcedEnabled() throws Exception {
        fx(() -> {
            CartView view = cartView(20);

            view.restaurant().setLatitude(null);
            view.button().setDisable(false);
            view.button().fire();

            assertTrue(view.button().isDisabled());
            assertEquals("—", view.label("totalValue").getText());
            verify(view.services(), never()).checkout(
                    any(), any(), anyString(), anyString(), any(), anyString());
            assertNull(view.session().cart().currentSubmissionId());

            view.restaurant().setLatitude(32.2211);
            invoke(view.controller(), "updateButton");
            assertFalse(view.button().isDisabled());

            view.address().setText("");
            assertTrue(view.button().isDisabled());
            assertEquals("—", view.label("deliveryValue").getText());
            return null;
        });
    }

    @Test
    void cartKeepsEmptyMinimumAndScheduledTimeProtectionsAndExpressFee() throws Exception {
        fx(() -> {
            CartView view = cartView(5);
            assertTrue(view.button().isDisabled());

            view.button().setDisable(false);
            view.button().fire();

            verify(view.services(), never()).checkout(
                    any(), any(), anyString(), anyString(), any(), anyString());

            view.session().cart().setQuantity(1, 4);
            invoke(view.controller(), "render");

            ComboBox<String> type =
                    (ComboBox<String>) view.controls().get("orderTypeCombo");
            type.setValue("Express");
            assertEquals("$5.75", view.label("deliveryValue").getText());

            type.setValue("Scheduled");
            TextField time =
                    (TextField) view.controls().get("scheduledTimeField");

            time.setText("not a time");
            assertTrue(view.button().isDisabled());

            time.setText("2000-01-01 00:00");
            assertTrue(view.button().isDisabled());

            time.setText(LocalDateTime.now().plusHours(2)
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            assertFalse(view.button().isDisabled());
            assertEquals("$0.75", view.label("deliveryValue").getText());

            view.session().cart().clear();
            invoke(view.controller(), "render");

            assertEquals("$0.00", view.label("totalValue").getText());
            assertTrue(view.button().isDisabled());
            return null;
        });
    }

    @Test
    void cartFailureCallbackCannotEnableAnInvalidQuoteAndRecoveryRetainsFailureFeedback() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch failed = new CountDownLatch(1);

        CartView view = fx(() -> {
            CartView cart = cartView(20);

            doAnswer(inv -> {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) {
                    throw new AssertionError("Checkout gate timed out");
                }
                throw new IllegalStateException("Simulated checkout failure");
            }).when(cart.services()).checkout(
                    any(), any(), anyString(), anyString(), any(), anyString());

            cart.label("feedbackLabel").textProperty().addListener((o, a, b) -> {
                if (b != null
                        && b.contains("Could not place your order. Please try again.")) {
                    failed.countDown();
                }
            });

            cart.button().fire();
            return cart;
        });

        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS));

            fx(() -> {
                assertTrue(view.controller().isMutating());
                view.address().setText("Unknown street");
                assertTrue(view.button().isDisabled());
                return null;
            });
        } finally {
            release.countDown();
        }

        assertTrue(failed.await(10, TimeUnit.SECONDS));

        fx(() -> {
            assertFalse(view.controller().isMutating());
            assertTrue(view.button().isDisabled());
            assertEquals("—", view.label("totalValue").getText());

            view.address().setText("Nablus");

            assertFalse(view.button().isDisabled());
            assertEquals(
                    "Could not place your order. Please try again.",
                    view.label("feedbackLabel").getText());
            assertFalse(view.label("feedbackLabel").getText()
                    .contains("Simulated checkout failure"));

            verify(view.services(), times(1)).checkout(
                    any(), any(), anyString(), anyString(), any(), anyString());
            return null;
        });
    }
}