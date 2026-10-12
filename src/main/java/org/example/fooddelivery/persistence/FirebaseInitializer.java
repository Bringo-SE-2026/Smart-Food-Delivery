package org.example.fooddelivery.persistence;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.cloud.firestore.Firestore;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.cloud.FirestoreClient;

import java.io.InputStream;

public class FirebaseInitializer {
    private static Firestore database;

    public static synchronized Firestore getDatabase() {
        if (database == null) {
            try {
                InputStream serviceAccount = FirebaseInitializer.class
                        .getClassLoader()
                        .getResourceAsStream("serviceAccountKey.json");

                if (serviceAccount == null) {
                    throw new RuntimeException("serviceAccountKey.json file not found in resources folder!");
                }

                FirebaseOptions options = FirebaseOptions.builder()
                        .setCredentials(GoogleCredentials.fromStream(serviceAccount))
                        .build();

                if (FirebaseApp.getApps().isEmpty()) {
                    FirebaseApp.initializeApp(options);
                }

                database = FirestoreClient.getFirestore();
                System.out.println("✅ Firebase connected successfully!");
            } catch (Exception e) {
                e.printStackTrace();
                throw new RuntimeException("Failed to initialize Firebase: " + e.getMessage());
            }
        }
        return database;
        }
}
