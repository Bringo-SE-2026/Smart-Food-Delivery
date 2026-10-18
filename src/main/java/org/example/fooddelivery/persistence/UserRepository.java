package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;

import java.util.ArrayList;
import java.util.List;

public class UserRepository {
    private static final List<User> users = new ArrayList<>();
    private FirebaseUserRepository firebaseRepo;

    static {
        users.add(new User("Nbogh", "124124.g", Role.Customer));
        users.add(new User("Raneem", "1234r", Role.Manger));
    }

    public UserRepository() {
        try {
            this.firebaseRepo = new FirebaseUserRepository();
        } catch (Exception e) {
            this.firebaseRepo = null;
        }
    }

    public void addUser(User user) {
        if (user != null) {
            users.add(user);
            if (firebaseRepo != null) {
                try {
                    firebaseRepo.save(user);
                } catch (Exception e) {
                    System.err.println("Could not sync with Firebase: " + e.getMessage());
                }
            }
        }
    }

    public User findByUsername(String username) {
        if (username == null) {
            return null;
        }

        if (firebaseRepo != null) {
            try {
                User dbUser = firebaseRepo.findByUsername(username);
                if (dbUser != null) {
                    return dbUser;
                }
            } catch (Exception ignored) {
            }
        }

        for (User user : users) {
            if (user.getUsername() != null && user.getUsername().equals(username)) {
                return user;
            }
        }

        return null;
    }

    public List<User> getAllUsers() {
        return new ArrayList<>(users);
    }
}