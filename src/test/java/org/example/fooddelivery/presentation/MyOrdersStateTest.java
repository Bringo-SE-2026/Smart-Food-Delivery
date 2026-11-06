package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MyOrdersStateTest {
    private MyOrdersState state;

    @BeforeEach
    void setUp() {
        state = new MyOrdersState();
    }

    private Order order(OrderStatus status, boolean paid) {
        return Order.restoreFromDatabase(12, null, null, List.of(), 20, 2,
                "Nablus", null, 23, paid, status);
    }

    @Test
    void testUnpaidPendingOrderAllowsCancellation() {
        assertTrue(state.canCancel(order(OrderStatus.PENDING, false), false));
    }

    @Test
    void testPaidPendingOrderCannotBeCancelled() {
        assertFalse(state.canCancel(order(OrderStatus.PENDING, true), false));
    }

    @Test
    void testOtherLifecycleStatesCannotBeCancelled() {
        for (OrderStatus status : OrderStatus.values()) {
            if (status != OrderStatus.PENDING) {
                assertFalse(state.canCancel(order(status, false), false), status.name());
            }
        }
    }

    @Test
    void testMissingSelectionOrStatusCannotBeCancelled() {
        assertFalse(state.canCancel(null, false));
        assertFalse(state.canCancel(new Order(), false));
    }

    @Test
    void testLoadingBlocksCancellationUntilCurrentRefreshCompletes() {
        Order pending = order(OrderStatus.PENDING, false);
        MyOrdersState.Refresh refresh = state.beginRefresh();

        assertTrue(state.isLoading());
        assertFalse(state.canCancel(pending, false));
        assertTrue(state.refreshSucceeded(refresh, false));
        assertFalse(state.isLoading());
        assertTrue(state.canCancel(pending, false));
    }

    @Test
    void testMutationBlocksCancellation() {
        assertFalse(state.canCancel(order(OrderStatus.PENDING, false), true));
    }

    @Test
    void testCheckoutWarningArrivingDuringRefreshSurvivesCompletion() {
        MyOrdersState.Refresh refresh = state.beginRefresh();
        state.showCheckout(12, " Order saved, but profile update failed. ");

        assertTrue(state.refreshSucceeded(refresh, false));
        assertEquals("Order saved, but profile update failed.", state.feedback());
    }

    @Test
    void testExistingCheckoutWarningSurvivesSubsequentRefreshes() {
        state.showCheckout(12, "Profile update failed.");
        MyOrdersState.Refresh first = state.beginRefresh();
        assertTrue(state.refreshSucceeded(first, false));
        MyOrdersState.Refresh second = state.beginRefresh();

        assertTrue(state.refreshSucceeded(second, false));
        assertEquals("Profile update failed.", state.feedback());
    }

    @Test
    void testBlankCheckoutWarningUsesSuccessMessage() {
        state.showCheckout(12, " ");

        assertEquals("Order #12 placed successfully.", state.feedback());
        assertTrue(state.refreshSucceeded(state.beginRefresh(), false));
        assertEquals("Order #12 placed successfully.", state.feedback());
    }

    @Test
    void testRefreshFailureReplacesCheckoutNoticeWithSafeError() {
        state.showCheckout(12, "Profile update failed.");
        MyOrdersState.Refresh refresh = state.beginRefresh();

        assertTrue(state.refreshFailed(refresh, "Unable to load orders. Please try again."));
        assertEquals("Unable to load orders. Please try again.", state.feedback());
        assertFalse(state.isLoading());
    }

    @Test
    void testSuccessfulReadRetryRestoresWarningAfterShowingLoadError() {
        state.showCheckout(12, "Profile update failed.");
        assertTrue(state.refreshFailed(state.beginRefresh(), "Unable to load orders."));
        assertEquals("Unable to load orders.", state.feedback());
        MyOrdersState.Refresh retry = state.beginRefresh();
        assertEquals("Unable to load orders.", state.feedback());

        assertTrue(state.refreshSucceeded(retry, false));
        assertEquals("Profile update failed.", state.feedback());
    }

    @Test
    void testRefreshSuccessDoesNotOverwriteNewerError() {
        MyOrdersState.Refresh refresh = state.beginRefresh();
        state.showError("The latest action failed.");

        assertTrue(state.refreshSucceeded(refresh, true));
        assertEquals("The latest action failed.", state.feedback());
    }

    @Test
    void testOlderRefreshFailureDoesNotOverwriteNewerError() {
        MyOrdersState.Refresh refresh = state.beginRefresh();
        state.showError("The latest action failed.");

        assertTrue(state.refreshFailed(refresh, "An older read failed."));
        assertEquals("The latest action failed.", state.feedback());
    }

    @Test
    void testSupersededCallbacksCannotCompleteCurrentRefresh() {
        MyOrdersState.Refresh old = state.beginRefresh();
        MyOrdersState.Refresh current = state.beginRefresh();
        state.showCheckout(12, "Keep this warning.");

        assertFalse(state.refreshSucceeded(old, true));
        assertFalse(state.refreshFailed(old, "Old failure."));
        assertTrue(state.isLoading());
        assertEquals("Keep this warning.", state.feedback());
        assertTrue(state.refreshSucceeded(current, false));
        assertFalse(state.isLoading());
    }

    @Test
    void testInvalidatedRefreshCannotApplyCallbacks() {
        MyOrdersState.Refresh refresh = state.beginRefresh();
        state.invalidateRefresh();
        state.showMessage("New screen state.");

        assertFalse(state.refreshSucceeded(refresh, true));
        assertFalse(state.refreshFailed(refresh, "Old failure."));
        assertEquals("New screen state.", state.feedback());
        assertFalse(state.isLoading());
    }

    @Test
    void testCompletedRefreshCannotApplyDuplicateCallback() {
        MyOrdersState.Refresh refresh = state.beginRefresh();
        assertTrue(state.refreshSucceeded(refresh, false));
        state.showError("A later action failed.");

        assertFalse(state.refreshFailed(refresh, "Duplicate callback."));
        assertEquals("A later action failed.", state.feedback());
    }

    @Test
    void testSuccessfulRetryClearsPreviousLoadError() {
        assertTrue(state.refreshFailed(state.beginRefresh(), "Load failed."));

        assertTrue(state.refreshSucceeded(state.beginRefresh(), true));
        assertEquals("No orders yet. Browse restaurants to get started.", state.feedback());
    }
}
