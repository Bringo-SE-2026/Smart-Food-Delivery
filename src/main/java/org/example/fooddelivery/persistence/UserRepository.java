package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;

import java.util.ArrayList;
import java.util.List;

public class UserRepository {
    private List<User> users=new ArrayList<>();

    public UserRepository(){
        users.add(new User("Nbogh","124124.g",Role.Customer));
        users.add(new User("Raneem","1234r",Role.Manger));
    }

    public User findByUsername(String username){
        for(User user :users){
            if(user.getUsername().equals(username)) {
                return user;
            }
        }
        return null;
    }
}
