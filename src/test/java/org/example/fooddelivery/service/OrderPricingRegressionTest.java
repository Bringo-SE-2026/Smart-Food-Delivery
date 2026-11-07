package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.service.strategy.PeakHourPricingStrategy;
import org.example.fooddelivery.service.strategy.PromotionalPricingStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderPricingRegressionTest {

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @Test
    void testDefaultOrderSeparatesNormalDeliveryChargeFromSubtotal() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 50.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));

        Order order = orderService.createOrder(customer, restaurant, items, 4.0, "Nablus");

        assertEquals(100.0, order.getTotalPrice(), 0.001);
        assertEquals(106.0, order.getFinalPrice(), 0.001);
        assertEquals(6.0, order.getDeliveryCharge(), 0.001);
        assertEquals(0.0, order.getPriceAdjustment(), 0.001);
    }

    @Test
    void testPromotionalPricingSeparatesDiscountFromDeliveryCharge() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 50.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));

        Order order = orderService.createOrder(customer, restaurant, items, 4.0, "Nablus");

        orderService.calculateOrderTotal(order.getOrderID(), 4.0, new PromotionalPricingStrategy());
        assertEquals(6.0, order.getDeliveryCharge(), 0.001);
        assertEquals(-15.0, order.getPriceAdjustment(), 0.001);
        assertEquals(91.0, order.getFinalPrice(), 0.001);
    }

    @Test
    void testPeakPricingSeparatesSurchargeFromDeliveryCharge() {
        OrderRepository orderRepo = OrderRepository.createIsolated();
        OrderService orderService = new OrderService(orderRepo);
        User customer = new User("Nbogh", "124124.g", Role.Customer);
        Restaurant restaurant = new Restaurant(1, "Burger King", true);
        MenuItem burger = new MenuItem(1, "Burger", 50.0, true);
        restaurant.addMenuItem(burger);
        List<OrderItem> items = List.of(new OrderItem(burger, 2));

        Order order = orderService.createOrder(customer, restaurant, items, 4.0, "Nablus");

        orderService.calculateOrderTotal(order.getOrderID(), 4.0, new PeakHourPricingStrategy());
        assertEquals(6.0, order.getDeliveryCharge(), 0.001);
        assertEquals(20.0, order.getPriceAdjustment(), 0.001);
        assertEquals(126.0, order.getFinalPrice(), 0.001);
    }

    @Test
    void testExpressCreationChargesSingleFeeAndNotifiesOnce() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        CustomerServices services = new CustomerServices(restRepo, orderRepo, userRepo, driverRepo);

        User customer = userRepo.findByUsername("Nbogh");
        Restaurant r1 = restRepo.findById(1);
        MenuItem burger = r1.getMenu().get(0);

        OrderService expressOrderService = new OrderService(OrderRepository.createIsolated());
        java.util.concurrent.atomic.AtomicInteger expressNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        expressOrderService.addObserver(o -> expressNotifications.incrementAndGet());
        ExpressOrder expressOrder = expressOrderService.createExpressOrder(
                customer, r1, List.of(new OrderItem(burger, 1)), 4.0, "Nablus");
        assertEquals(31.0, expressOrder.getFinalPrice(), 0.001);
        assertEquals(1, expressNotifications.get(), "Express order creation must notify observers exactly once");
    }
}