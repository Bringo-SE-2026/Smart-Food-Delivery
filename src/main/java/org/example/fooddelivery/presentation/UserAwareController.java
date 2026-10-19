package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.User;

public interface UserAwareController {
    void setCurrentUser(User user);
}
