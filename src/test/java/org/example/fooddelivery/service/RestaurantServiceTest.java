package org.example.fooddelivery.service;
import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.persistence.RestaurantRepository;
import org.example.fooddelivery.domain.Restaurant;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;


public class RestaurantServiceTest {
    @Test
    void testGetOpenRestaurants()
    {
        RestaurantRepository restaurantRepository=new RestaurantRepository();
        RestaurantService restaurantService=new RestaurantService(restaurantRepository);

        Restaurant restaurant=new Restaurant(1,"Burger King",true);
        List<Restaurant>expList=new ArrayList<>();
        expList.add(restaurant);

        List <Restaurant> l=restaurantService.getOpenRestaurants();
        assertEquals(l.size(),expList.size());
        assertEquals(l.getFirst().getId(),expList.getFirst().getId());
    }
    @Test
    void testNoOpenRestaurants()
    {
        RestaurantRepository restaurantRepository=new RestaurantRepository();
        RestaurantService restaurantService=new RestaurantService(restaurantRepository);

        List<Restaurant> l=restaurantRepository.getAllRestaurants();
        l.clear();
        l.add(new Restaurant(3,"Pizza Time",false));

        assertTrue (restaurantService.getOpenRestaurants().isEmpty());
    }

    @Test
    void testAvailableMenuForOpenRestaurant()
    {
        RestaurantRepository restaurantRepository=new RestaurantRepository();
        RestaurantService restaurantService=new RestaurantService(restaurantRepository);

        List<MenuItem> expMenu=new ArrayList<>();
        expMenu.add(new MenuItem(1, "Burger", 20.0, true));

        List<MenuItem> l=restaurantService.getAvailableMenu(1);
        assertEquals(l.size(),expMenu.size());
        assertEquals(l.getFirst().getId(),expMenu.getFirst().getId());
        assertEquals(l.getFirst().getPrice(),expMenu.getFirst().getPrice());

    }

    @Test
    void testNoAvailableMenuItems()
    {
        RestaurantRepository restaurantRepository=new RestaurantRepository();
        RestaurantService restaurantService=new RestaurantService(restaurantRepository);
        List <MenuItem>menu= restaurantRepository.getAllRestaurants().getFirst().getMenu();

        menu.removeFirst();
        assertTrue(restaurantService.getAvailableMenu(1).isEmpty());
    }

    @Test
    void testClosedRestaurant()
    {
        RestaurantRepository restaurantRepository=new RestaurantRepository();
        RestaurantService restaurantService=new RestaurantService(restaurantRepository);

        List <MenuItem> l= restaurantService.getAvailableMenu(2);
        assertNull(l);
    }

    @Test
    void testRestaurantNotFound()
    {
        RestaurantRepository restaurantRepository=new RestaurantRepository();
        RestaurantService restaurantService=new RestaurantService(restaurantRepository);

        List <MenuItem> l= restaurantService.getAvailableMenu(3);
        assertNull(l);
    }


}
