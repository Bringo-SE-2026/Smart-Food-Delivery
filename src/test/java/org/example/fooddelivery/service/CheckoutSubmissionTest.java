package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CheckoutSubmissionTest {
    private RestaurantRepository restaurants;
    private OrderRepository orders;
    private UserRepository users;
    private CustomerServices service;
    private User customer;
    private OrderObserver observer;
    private int initialOrders;

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.setDatabaseUrlForTesting("");
        restaurants = new RestaurantRepository(false);
        orders = spy(new OrderRepository(false));
        users = spy(new UserRepository(false));
        service = new CustomerServices(restaurants, orders, users, new DriverRepository(false));
        customer = new User("checkout-test", "password", Role.Customer, "Customer", "0599000000", 32.2211, 35.2544);
        customer.setAddress("Nablus");
        observer = mock(OrderObserver.class);
        service.orders().addObserver(observer);
        initialOrders = orders.getAllOrders().size();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
    }

    private ShoppingCart.Snapshot snapshot(String id, int quantity) {
        Restaurant restaurant = restaurants.findById(1);
        return new ShoppingCart.Snapshot(restaurant,
                List.of(new OrderItem(restaurant.getMenu().get(0), quantity)), id);
    }

    private void failProfile() {
        doThrow(new IllegalStateException("Profile unavailable")).when(users).updateUser(any(User.class));
    }

    private void assertCreated(int count) {
        assertEquals(initialOrders + count, orders.getAllOrders().size());
        verify(observer, times(count)).update(any(Order.class));
        verify(orders, times(count)).insertOrder(any(Order.class));
    }

    @Test
    void successfulCheckoutWithUnchangedAddressIsIdempotent() {
        ShoppingCart.Snapshot cart = snapshot("success", 1);
        Order first = service.checkout(customer, cart, "Nablus");
        Order replay = service.checkout(customer, cart, "Nablus");
        assertEquals(first.getOrderID(), replay.getOrderID());
        verify(users, never()).updateUser(any(User.class));
        assertCreated(1);
    }

    @Test
    void successfulProfileUpdateDoesNotEraseCompletedSubmission() {
        ShoppingCart.Snapshot cart = snapshot("profile-success", 1);
        Order first = service.checkout(customer, cart, "Rafidia");
        assertEquals(first.getOrderID(), service.checkout(customer, cart, "Rafidia").getOrderID());
        assertEquals("Rafidia", customer.getAddress());
        verify(users, times(1)).updateUser(any(User.class));
        assertCreated(1);
    }

    @Test
    void profileRecoveryAndLaterRetriesReuseSavedOrder() {
        failProfile();
        ShoppingCart.Snapshot cart = snapshot("recover", 1);
        Order first = service.checkout(customer, cart, "Rafidia");
        assertNotNull(service.consumeLastCheckoutWarning());
        assertEquals("Nablus", customer.getAddress());
        assertEquals(first.getOrderID(), service.checkout(customer, cart, "Rafidia").getOrderID());
        doCallRealMethod().when(users).updateUser(any(User.class));
        assertEquals(first.getOrderID(), service.checkout(customer, cart, "Rafidia").getOrderID());
        assertNull(service.getLastCheckoutWarning());
        assertEquals("Rafidia", customer.getAddress());
        assertEquals(first.getOrderID(), service.checkout(customer, cart, "Rafidia").getOrderID());
        verify(users, times(3)).updateUser(any(User.class));
        assertCreated(1);
    }

    @Test
    void anotherSubmissionDoesNotReplaceEarlierPendingProfileRecord() {
        failProfile();
        ShoppingCart.Snapshot a = snapshot("A", 1);
        ShoppingCart.Snapshot b = snapshot("B", 1);
        Order first = service.checkout(customer, a, "Rafidia");
        Order second = service.checkout(customer, b, "Beit Wazan");
        assertNotEquals(first.getOrderID(), second.getOrderID());
        assertEquals(first.getOrderID(), service.checkout(customer, a, "Rafidia").getOrderID());
        assertEquals(second.getOrderID(), service.checkout(customer, b, "Beit Wazan").getOrderID());
        assertEquals("Nablus", customer.getAddress());
        assertCreated(2);
    }

    @Test
    void cancelledSubmissionReplayReturnsCancelledOrderWithoutProfileWrite() {
        failProfile();
        ShoppingCart.Snapshot cart = snapshot("cancelled", 1);
        Order first = service.checkout(customer, cart, "Rafidia");
        service.cancel(customer, first.getOrderID());
        Order replay = service.checkout(customer, cart, "Rafidia");
        assertEquals(first.getOrderID(), replay.getOrderID());
        assertEquals(OrderStatus.CANCELLED, replay.getOrderStatus());
        assertEquals(initialOrders + 1, orders.getAllOrders().size());
        verify(users, times(1)).updateUser(any(User.class));
        verify(observer, times(2)).update(any(Order.class));
    }

    @Test
    void deliveredSubmissionReplayDoesNotCreateAnOrder() {
        ShoppingCart.Snapshot cart = snapshot("delivered", 1);
        Order first = service.checkout(customer, cart, "Nablus");
        for (OrderStatus status : List.of(OrderStatus.CONFIRMED, OrderStatus.PREPARING,
                OrderStatus.READY, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED)) {
            first.setOrderStatus(status);
        }
        Order replay = service.checkout(customer, cart, "Nablus");
        assertEquals(first.getOrderID(), replay.getOrderID());
        assertEquals(OrderStatus.DELIVERED, replay.getOrderStatus());
        assertCreated(1);
    }

    @Test
    void newIdsAllowIdenticalOrdersBeforeAndAfterCancellation() {
        failProfile();
        Order first = service.checkout(customer, snapshot("new-1", 1), "Rafidia");
        Order second = service.checkout(customer, snapshot("new-2", 1), "Rafidia");
        service.cancel(customer, first.getOrderID());
        Order third = service.checkout(customer, snapshot("new-3", 1), "Rafidia");
        assertNotEquals(first.getOrderID(), second.getOrderID());
        assertNotEquals(first.getOrderID(), third.getOrderID());
        assertNotEquals(second.getOrderID(), third.getOrderID());
        assertEquals(OrderStatus.PENDING, third.getOrderStatus());
        assertEquals(initialOrders + 3, orders.getAllOrders().size());
        verify(observer, times(4)).update(any(Order.class));
    }

    @Test
    void conflictingQuantityAddressAndTypeAreRejectedWithoutProfileChanges() {
        failProfile();
        ShoppingCart.Snapshot original = snapshot("conflict", 1);
        Order first = service.checkout(customer, original, "Rafidia", "Standard", null);
        assertThrows(IllegalArgumentException.class,
                () -> service.checkout(customer, snapshot("conflict", 2), "Beit Wazan", "Express", null));
        assertEquals("Nablus", customer.getAddress());
        assertEquals("Rafidia", first.getDeliveryAddress());
        assertInstanceOf(StandardOrder.class, first);
        verify(users, times(1)).updateUser(any(User.class));
        assertCreated(1);
    }

    @Test
    void eachPayloadFieldIsCheckedIndependently() {
        ShoppingCart.Snapshot original = snapshot("fields", 1);
        service.checkout(customer, original, "Nablus");
        Restaurant other = new Restaurant(88, "Other", true);
        List<ShoppingCart.Snapshot> conflicts = List.of(
                new ShoppingCart.Snapshot(other, original.items(), "fields"),
                snapshot("fields", 2),
                new ShoppingCart.Snapshot(original.restaurant(), List.of(new OrderItem(new MenuItem(999,"Burger",20,true),1)),"fields"));
        for (ShoppingCart.Snapshot changed : conflicts) {
            assertThrows(IllegalArgumentException.class, () -> service.checkout(customer, changed, "Nablus"));
        }
        assertThrows(IllegalArgumentException.class, () -> service.checkout(customer, original, "Rafidia"));
        assertThrows(IllegalArgumentException.class, () -> service.checkout(customer, original, "Nablus", "Express", null));
        assertCreated(1);
    }

    @Test
    void conflictingScheduledTimeIsRejected() {
        ShoppingCart.Snapshot cart = snapshot("schedule", 1);
        LocalDateTime time = LocalDateTime.now().plusDays(2);
        Order first = service.checkout(customer, cart, "Nablus", "Scheduled", time);
        assertThrows(IllegalArgumentException.class,
                () -> service.checkout(customer, cart, "Nablus", "Scheduled", time.plusHours(1)));
        assertEquals(first.getOrderID(), service.checkout(customer, cart, "Nablus", "Scheduled", time).getOrderID());
        assertCreated(1);
    }

    @Test
    void differentCustomersCannotReceiveEachOthersOrder() {
        ShoppingCart.Snapshot cart = snapshot("shared-id", 1);
        Order first = service.checkout(customer, cart, "Nablus");
        User other = new User("other-customer", "password", Role.Customer, "Other", "059",32.2211,35.2544);
        other.setAddress("Nablus");
        assertThrows(SecurityException.class, () -> service.checkout(other, cart, "Nablus"));
        assertEquals(first.getOrderID(), service.checkout(customer, cart, "Nablus").getOrderID());
        assertCreated(1);
    }

    @Test
    void completedRequestIsReplayedEvenWhenTheLiveMenuChanges() {
        ShoppingCart.Snapshot cart = snapshot("menu-change", 1);
        Order first = service.checkout(customer, cart, "Nablus");
        Restaurant closed = restaurants.findById(1).copy();
        closed.setOpen(false);
        restaurants.saveRestaurant(closed);
        assertEquals(first.getOrderID(), service.checkout(customer, cart, "Nablus").getOrderID());
        assertCreated(1);
    }

    @Test
    void failedOrderWriteCanBeRetriedWithTheSameId() {
        ShoppingCart.Snapshot cart = snapshot("write-failed", 1);
        doThrow(new IllegalStateException("Order unavailable")).doCallRealMethod().when(orders).insertOrder(any(Order.class));
        assertThrows(IllegalStateException.class, () -> service.checkout(customer, cart, "Nablus"));
        verifyNoInteractions(observer);
        Order saved = service.checkout(customer, cart, "Nablus");
        assertEquals(saved.getOrderID(), service.checkout(customer, cart, "Nablus").getOrderID());
        assertEquals(initialOrders + 1, orders.getAllOrders().size());
        verify(observer, times(1)).update(any(Order.class));
    }

    @Test
    void concurrentRetriesCreateAndNotifyExactlyOnce() throws Exception {
        ShoppingCart.Snapshot cart = snapshot("concurrent", 1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Order>> calls = new ArrayList<>();
            for (int i=0;i<8;i++) calls.add(pool.submit(() -> { start.await(); return service.checkout(customer,cart,"Nablus"); }));
            start.countDown();
            int id = calls.get(0).get(5, TimeUnit.SECONDS).getOrderID();
            for (Future<Order> call : calls) assertEquals(id, call.get(5, TimeUnit.SECONDS).getOrderID());
            assertCreated(1);
        } finally { pool.shutdownNow(); }
    }

    @Test
    void concurrentConflictingPayloadsHaveOneWinner() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Order>> calls = new ArrayList<>();
            for (int quantity=1;quantity<=2;quantity++) {
                ShoppingCart.Snapshot cart = snapshot("concurrent-conflict",quantity);
                calls.add(pool.submit(() -> { start.await(); return service.checkout(customer,cart,"Nablus"); }));
            }
            start.countDown();
            int succeeded=0, rejected=0;
            for (Future<Order> call : calls) {
                try { assertNotNull(call.get(5,TimeUnit.SECONDS)); succeeded++; }
                catch (ExecutionException ex) { assertInstanceOf(IllegalArgumentException.class,ex.getCause()); rejected++; }
            }
            assertEquals(1,succeeded); assertEquals(1,rejected); assertCreated(1);
        } finally { pool.shutdownNow(); }
    }

    @Test
    void cartRetainsIdentityForRetryAndResetsForNewOrder() {
        ShoppingCart cart = new ShoppingCart();
        Restaurant restaurant = restaurants.findById(1);
        cart.add(restaurant, restaurant.getMenu().get(0), 1);
        ShoppingCart.Snapshot first = cart.checkoutSnapshot("Nablus", "Standard", null);
        assertSame(first, cart.checkoutSnapshot(" Nablus ", "standard", null));
        cart.invalidateCheckoutSubmission();
        assertNotEquals(first.submissionId(), cart.checkoutSnapshot("Nablus").submissionId());
        assertNotEquals(cart.snapshot().submissionId(), cart.snapshot().submissionId());
    }

    @Test
    void cartRotatesIdentityForEachEditablePayloadField() {
        ShoppingCart cart = new ShoppingCart();
        Restaurant restaurant = restaurants.findById(1);
        int itemId = restaurant.getMenu().get(0).getId();
        cart.add(restaurant, restaurant.getMenu().get(0), 1);
        String previous = cart.checkoutSnapshot("Nablus").submissionId();
        cart.setQuantity(itemId, 2);
        String next = cart.checkoutSnapshot("Nablus").submissionId();
        assertNotEquals(previous, next);
        previous = next;
        next = cart.checkoutSnapshot("Rafidia").submissionId();
        assertNotEquals(previous, next);
        previous = next;
        next = cart.checkoutSnapshot("Rafidia", "Express", null).submissionId();
        assertNotEquals(previous, next);
        previous = next;
        LocalDateTime time = LocalDateTime.now().plusDays(2);
        next = cart.checkoutSnapshot("Rafidia", "Scheduled", time).submissionId();
        assertNotEquals(previous, next);
        previous = next;
        next = cart.checkoutSnapshot("Rafidia", "Scheduled", time.plusHours(1)).submissionId();
        assertNotEquals(previous, next);
        cart.clear();
        assertNull(cart.currentSubmissionId());
        assertThrows(IllegalStateException.class, () -> cart.checkoutSnapshot("Nablus"));
    }
}