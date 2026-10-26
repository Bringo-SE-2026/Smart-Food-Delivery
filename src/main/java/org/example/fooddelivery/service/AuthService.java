package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.UserRepository;

public class AuthService {
    private final UserRepository userRepository;

    public AuthService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public User login(String userName, String password) {
        if (userName == null || userName.trim().isEmpty() || password == null || password.trim().isEmpty()) {
            throw new IllegalArgumentException("Username and password must not be empty");
        }

        User user = userRepository.findByUsername(userName);
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }

        if (!password.equals(user.getPassword())) {
            throw new IllegalArgumentException("Invalid password");
        }

        return user;
    }

    public User register(User user) {
        if (user == null
                || user.getUsername() == null
                || user.getUsername().trim().isEmpty()
                || user.getPassword() == null
                || user.getPassword().trim().isEmpty()) {
            throw new IllegalArgumentException("Username and password must not be empty");
        }
        user.setRole(Role.Customer);
        userRepository.addUser(user);
        return user;
    }
}
