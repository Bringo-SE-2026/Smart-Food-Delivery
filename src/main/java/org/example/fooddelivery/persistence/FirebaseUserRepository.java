package org.example.fooddelivery.persistence;

import com.google.api.core.ApiFuture;
import com.google.cloud.firestore.DocumentReference;
import com.google.cloud.firestore.DocumentSnapshot;
import com.google.cloud.firestore.Firestore;
import com.google.cloud.firestore.WriteResult;
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;

import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public class FirebaseUserRepository {
    private static final Logger LOGGER = Logger.getLogger(FirebaseUserRepository.class.getName());
    private final Firestore db;

    public FirebaseUserRepository() {
        this.db = FirebaseInitializer.getDatabase();
    }

    public void save(User user) {
        try {
            Map<String, Object> data = new HashMap<>();
            data.put("username", user.getUsername());
            data.put("password", user.getPassword());
            data.put("role", user.getRole() != null ? user.getRole().name() : "Customer");

            if (user.getFullName() != null) {
                data.put("fullName", user.getFullName());
            }
            if (user.getPhone() != null) {
                data.put("phone", user.getPhone());
            }
            if (user.getLatitude() != null) {
                data.put("latitude", user.getLatitude());
            }
            if (user.getLongitude() != null) {
                data.put("longitude", user.getLongitude());
            }
            if (user.getAddress() != null) {
                data.put("address", user.getAddress());
            }

            ApiFuture<WriteResult> result = db.collection("users")
                    .document(user.getUsername())
                    .set(data);

            result.get();
            System.out.println("🔥 [Firebase] User saved successfully in Firestore: " + user.getUsername());
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Failed to save user in Firebase", e);
        }
    }

    public User findByUsername(String username) {
        try {
            DocumentReference docRef = db.collection("users").document(username);
            ApiFuture<DocumentSnapshot> future = docRef.get();
            DocumentSnapshot document = future.get();

            if (document.exists()) {
                String pass = document.getString("password");
                String roleStr = document.getString("role");
                Role role = Role.Customer;
                try {
                    if (roleStr != null) {
                        role = Role.valueOf(roleStr);
                    }
                } catch (IllegalArgumentException ex) {
                    role = Role.Customer;
                }

                User user = new User(username, pass, role);
                user.setFullName(document.getString("fullName"));
                user.setPhone(document.getString("phone"));
                user.setLatitude(document.getDouble("latitude"));
                user.setLongitude(document.getDouble("longitude"));
                user.setAddress(document.getString("address"));
                return user;
            }
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "User not found in Firebase or connection error: " + username);
        }
        return null;
    }
}