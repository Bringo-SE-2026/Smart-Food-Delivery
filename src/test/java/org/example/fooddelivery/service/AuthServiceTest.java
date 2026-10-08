package org.example.fooddelivery.service;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.example.fooddelivery.persistence.UserRepository;

public class AuthServiceTest {
    @Test
    void testValidLogin()
    {
        String userName="Nbogh";
        String password="124124.g";

        UserRepository userRepository=new UserRepository();
        AuthService authService=new AuthService(userRepository);

      assertTrue(authService.login(userName,password));
    }
    @Test
    void testInvalidPassword()
    {
        String userName="Nbogh";
        String password="124124";

        UserRepository userRepository=new UserRepository();
        AuthService authService=new AuthService(userRepository);

        assertFalse(authService.login(userName,password));
    }
    @Test
    void testUserNotFound()
    {
        String userName="Sama";
        String password="124124";

        UserRepository userRepository=new UserRepository();
        AuthService authService=new AuthService(userRepository);

        assertFalse(authService.login(userName,password));
    }

}
