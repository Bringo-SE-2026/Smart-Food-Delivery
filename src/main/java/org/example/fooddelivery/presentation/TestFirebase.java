package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.Restaurant;
import org.example.fooddelivery.domain.Role;
import org.example.fooddelivery.domain.User;
import org.example.fooddelivery.persistence.FirebaseOrderRepository;

import java.util.Collections;

public class TestFirebase {
    public static void main(String[] args) {

        try {
            FirebaseOrderRepository repo = new FirebaseOrderRepository();

            User testUser = new User("Lana", "123456", Role.Customer);

            Restaurant testRestaurant = new Restaurant(1, "Pizza Hut", true);

            Order testOrder = new Order(
                    101,
                    testUser,
                    testRestaurant,
                    Collections.emptyList(),
                    45.5,
                    3.5,
                    "Nablus - Main Street"
            );

            repo.saveOrder(testOrder);

            System.out.println("done");

        } catch (Exception e) {
            System.err.println("wrong");
            e.printStackTrace();
        }
    }
}