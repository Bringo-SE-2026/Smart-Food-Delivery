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

public class FirebaseUserRepository {
    private final Firestore db;

    public FirebaseUserRepository() {
        this.db = FirebaseInitializer.getDatabase();
    }

    public void save(User user) {
        try {
            Map<String, Object> data = new HashMap<>();
            data.put("username", user.getUsername());
            data.put("password", user.getPassword());
            data.put("role", user.getRole().name());

            ApiFuture<WriteResult> result = db.collection("users")
                    .document(user.getUsername())
                    .set(data);

            result.get();
        } catch (Exception e) {
            e.printStackTrace();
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
                Role role = Role.valueOf(roleStr);
                return new User(username, pass, role);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }
}
