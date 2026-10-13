package org.example.fooddelivery.domain;

public class User {
    private String username;
    private String password;
    private Role role;

    public User(){

    }
    public User(String username,String password,Role role){
        this.username=username;
        this.password=password;
        this.role=role;
    }
    public String getUsername(){
        return username;
    }
    public String getPassword(){
        return password;
    }
    public Role getRole(){
        return role;
    }
}
