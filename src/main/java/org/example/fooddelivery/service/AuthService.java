package org.example.fooddelivery.service;
import org.example.fooddelivery.persistence.UserRepository;
import org.example.fooddelivery.domain.User;

public class AuthService {
     private final UserRepository userRepository;

    public AuthService(UserRepository userRepository)
    {
        this.userRepository =userRepository;

    }
    public boolean login(String userName,String password)
    {
        User user = userRepository.findByUsername(userName);
        if(user==null)
        {
            return false;
        }
        return password.equals(user.getPassword()) ;
    }
}
