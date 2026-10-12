package org.example.fooddelivery.persistence;

import com.google.api.core.ApiFuture;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.WriteResult;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;

import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public class FirebaseOrderRepository {

    private static final Logger logger = Logger.getLogger(FirebaseOrderRepository.class.getName());
    private final Firestore db;

    public FirebaseOrderRepository() {
        this.db = FirebaseInitializer.getDatabase();
    }

    public void saveOrder(Order order) {
        try {
            Map<String, Object> data = new HashMap<>();
            data.put("orderId", order.getOrderID());
            data.put("customer", order.getCustomer().getUsername());
            data.put("restaurant", order.getRestaurant().getName());
            data.put("totalPrice", order.getTotalPrice());
            data.put("status", order.getOrderStatus().name());
            data.put("deliveryAddress", order.getDeliveryAddress());
            String idStr = String.valueOf(order.getOrderID());

            ApiFuture<WriteResult> result = db.collection("orders")
                    .document(idStr)
                    .set(data);

            result.get();
            logger.info(() -> "Order " + idStr + " saved successfully to Firebase!");
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to save order to Firebase", e);
        }
    }

    public void updateStatus(String orderId, OrderStatus status) {
        try {
            db.collection("orders").document(orderId).update("status", status.name()).get();
            logger.info(() -> "Order " + orderId + " status updated to " + status.name());
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to update order status", e);
        }
    }

    public void updateStatus(int orderId, OrderStatus status) {
        updateStatus(String.valueOf(orderId), status);
    }
}