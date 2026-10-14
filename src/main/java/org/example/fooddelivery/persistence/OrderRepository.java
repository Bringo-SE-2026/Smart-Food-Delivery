package org.example.fooddelivery.persistence;
import org.example.fooddelivery.domain.*;

import java.util.ArrayList;
import java.util.List;

public class OrderRepository implements OrderStorage {
    private List <Order> orderList=new ArrayList<>();
    public OrderRepository()
    {
        List <OrderItem>orderItemList=new ArrayList<>();
        MenuItem menuItem=new MenuItem(1, "Burger", 20.0, true);

        orderItemList.add(new OrderItem(menuItem,3));
        User customer=new User("Ahmad","123123", Role.Customer);
        Restaurant restaurant=new Restaurant(1, "Burger King", true);
        restaurant.addMenuItem(menuItem);
        Order order=new Order(1,customer,restaurant,orderItemList,
                60.0,5.0,"Nablus");
        orderList.add(order);
    }

    public List<Order> getAllOrders() {
        return new ArrayList<>(orderList);
    }
    @Override
    public void saveOrder(Order order) {
        for (int i = 0; i < orderList.size(); i++) {
            if (orderList.get(i).getOrderID() == order.getOrderID()) {
                orderList.set(i, order);
                return;
            }
        }

        orderList.add(order);
    }
    @Override
    public Order findById(int orderID) {
        for (Order order : orderList) {
            if (order.getOrderID() == orderID) {
                return order;
            }
        }
        return null;
    }

}
