package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.User;
import org.junit.jupiter.api.Test;
import org.example.fooddelivery.persistence.UserRepository;

import static org.junit.jupiter.api.Assertions.*;

public class AuthServiceTest {
    @Test
    void testValidLogin() {
        String userName = "Nbogh";
        String password = "124124.g";

        UserRepository userRepository = new UserRepository();
        AuthService authService = new AuthService(userRepository);

        User loggedInUser = authService.login(userName, password);

        assertNotNull(loggedInUser);
        assertEquals("Nbogh", loggedInUser.getUsername());
    }

    @Test
    void testInvalidPassword() {
        String userName = "Nbogh";
        String password = "124124";

        UserRepository userRepository = new UserRepository();
        AuthService authService = new AuthService(userRepository);

        assertThrows(IllegalArgumentException.class, () -> {
            authService.login(userName, password);
        });

    }

    @Test
    void testUserNotFound() {
        String userName = "Sama";
        String password = "124124";

        UserRepository userRepository = new UserRepository();
        AuthService authService = new AuthService(userRepository);

        assertThrows(IllegalArgumentException.class, () -> {
            authService.login(userName, password);
        });

    }
    @Test
    void testLoginWithEmptyOrNullCredentials() {
        UserRepository userRepository = new UserRepository();
        AuthService authService = new AuthService(userRepository);

        assertThrows(IllegalArgumentException.class, () -> authService.login(null, "123"));
        assertThrows(IllegalArgumentException.class, () -> authService.login("", "123"));
        assertThrows(IllegalArgumentException.class, () -> authService.login("Nbogh", null));
        assertThrows(IllegalArgumentException.class, () -> authService.login("Nbogh", "   "));
    }

    @Test
    void testLoginTrimsUsernameButPreservesPasswordWhitespace() {
        UserRepository users = new UserRepository(false);
        AuthService auth = new AuthService(users);
        User account = new User("whitespace-login", " secret99 ", org.example.fooddelivery.domain.Role.Customer);
        auth.register(account);

        User signedIn = auth.login(" whitespace-login ", " secret99 ");
        assertEquals(account.getUsername(), signedIn.getUsername());
        assertEquals(account.getPassword(), signedIn.getPassword());
        assertThrows(IllegalArgumentException.class, () -> auth.login("whitespace-login", "secret99"));
    }

    @Test
    void testLoginUsesUsernameRatherThanFullName() {
        UserRepository users = new UserRepository(false);
        AuthService auth = new AuthService(users);
        User account = new User("username-only-login", "secret99", org.example.fooddelivery.domain.Role.Customer);
        account.setFullName("Display Customer");
        auth.register(account);

        assertThrows(IllegalArgumentException.class, () -> auth.login("Display Customer", "secret99"));
        assertEquals(account.getUsername(), auth.login("username-only-login", "secret99").getUsername());
    }

}
