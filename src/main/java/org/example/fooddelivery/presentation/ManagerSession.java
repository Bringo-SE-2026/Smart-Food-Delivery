package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.service.ManagerServices;

import java.util.Objects;

public final class ManagerSession {
    private User user;
    private final ManagerServices services;
    private boolean closed;

    public ManagerSession(User user) {
        this(user, new ManagerServices());
    }

    public ManagerSession(User user, ManagerServices services) {
        ManagerServices.requireManager(user);
        this.user = user;
        this.services = Objects.requireNonNull(services);
    }

    public User user() {
        return user;
    }

    public void setUser(User updated) {
        ManagerServices.requireManager(updated);
        this.user = updated;
    }

    public ManagerServices services() {
        return services;
    }

    public boolean isClosed() {
        return closed;
    }

    public void close() {
        closed = true;
    }
}
