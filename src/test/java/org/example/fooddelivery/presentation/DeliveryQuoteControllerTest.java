package org.example.fooddelivery.presentation;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class DeliveryQuoteControllerTest {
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

    @AfterEach void cleanup() {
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
}