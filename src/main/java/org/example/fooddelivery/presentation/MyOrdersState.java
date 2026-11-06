package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;

final class MyOrdersState {
    record Refresh(long sequence, long messageVersion) {}

    private enum MessageKind { NORMAL, CHECKOUT, ERROR }

    private long sequence;
    private long messageVersion;
    private boolean loading;
    private String feedback = "";
    private String checkoutNotice;
    private MessageKind messageKind = MessageKind.NORMAL;

    boolean isLoading() {
        return loading;
    }

    String feedback() {
        return feedback;
    }

    boolean canCancel(Order order, boolean mutating) {
        return !loading && !mutating && order != null
                && order.getOrderStatus() == OrderStatus.PENDING && !order.isPaid();
    }

    Refresh beginRefresh() {
        loading = true;
        return new Refresh(++sequence, messageVersion);
    }

    boolean refreshSucceeded(Refresh refresh, boolean empty) {
        if (!finish(refresh)) return false;
        if (refresh.messageVersion() == messageVersion) {
            if (checkoutNotice != null) setFeedback(checkoutNotice, MessageKind.CHECKOUT);
            else setFeedback(empty ? "No orders yet. Browse restaurants to get started." : "",
                    MessageKind.NORMAL);
        }
        return true;
    }

    boolean refreshFailed(Refresh refresh, String error) {
        if (!finish(refresh)) return false;
        if (refresh.messageVersion() == messageVersion || messageKind != MessageKind.ERROR) {
            showError(error);
        }
        return true;
    }

    void invalidateRefresh() {
        sequence++;
        loading = false;
    }

    void showCheckout(int orderId, String warning) {
        checkoutNotice = warning != null && !warning.isBlank()
                ? warning.trim() : "Order #" + orderId + " placed successfully.";
        setFeedback(checkoutNotice, MessageKind.CHECKOUT);
    }

    void showMessage(String message) {
        checkoutNotice = null;
        setFeedback(message, MessageKind.NORMAL);
    }

    void showError(String message) {
        setFeedback(message, MessageKind.ERROR);
    }

    private void setFeedback(String message, MessageKind kind) {
        feedback = message;
        messageKind = kind;
        messageVersion++;
    }

    private boolean finish(Refresh refresh) {
        if (!loading || refresh.sequence() != sequence) return false;
        loading = false;
        return true;
    }
}
