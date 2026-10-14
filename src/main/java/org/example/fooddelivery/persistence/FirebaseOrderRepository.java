package org.example.fooddelivery.persistence;

import com.google.api.core.ApiFuture;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.WriteResult;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;

import java.util.logging.Level;
import java.util.logging.Logger;

public class FirebaseOrderRepository implements OrderStorage {

    private static final Logger logger = Logger.getLogger(FirebaseOrderRepository.class.getName());
    private final Firestore db;

    public FirebaseOrderRepository() {
        this.db = FirebaseInitializer.getDatabase();
    }

    @Override
    public void saveOrder(Order order) {
        try {
            String idStr = String.valueOf(order.getOrderID());
            db.collection("orders").document(idStr).set(order).get();
            logger.info(() -> "Order " + idStr + " saved/updated successfully!");
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to save order to Firebase", e);
        }
    }
    @Override
    public Order findById(int orderId) {
        try {
            DocumentSnapshot snapshot = db.collection("orders")
                    .document(String.valueOf(orderId))
                    .get()
                    .get();

            if (snapshot.exists()) {
                return snapshot.toObject(Order.class);
            }
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to find order " + orderId, e);
        }
        return null;
    }

    public void updateStatus(int orderId, OrderStatus status) {
        try {
            db.collection("orders")
                    .document(String.valueOf(orderId))
                    .update("orderStatus", status.name())
                    .get();
            logger.info(() -> "Order " + orderId + " status updated to " + status.name());
        } catch (Exception e) {
            logger.log(Level.SEVERE, "Failed to update order status", e);
        }
    }
}