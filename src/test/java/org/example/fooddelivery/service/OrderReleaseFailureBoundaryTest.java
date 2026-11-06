package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.*;
import org.junit.jupiter.api.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OrderReleaseFailureBoundaryTest {
    @BeforeEach void setUp() { DatabaseConnection.resetConnectionState();DatabaseConnection.setDatabaseUrlForTesting(""); }
    @AfterEach void tearDown() { DatabaseConnection.resetConnectionState(); }

    @Test void testFailedCancellationWithoutDriverRepositoryPreservesAssignedAvailability() {
        Driver driver=new Driver(1,"Driver",1,1);driver.setAvailable(false);
        Order order=StandardOrder.restoreFromDatabase(100,null,null,List.of(),20,3,"Nablus",driver,25,false,OrderStatus.PENDING);
        OrderStorage storage=mock(OrderStorage.class);when(storage.findById(100)).thenReturn(order);
        IllegalStateException problem=new IllegalStateException("save failed");
        doThrow(problem).when(storage).saveOrder(any());
        assertSame(problem,assertThrows(IllegalStateException.class,()->new OrderService(storage).cancelOrder(100)));
        assertEquals(OrderStatus.PENDING,order.getOrderStatus());assertFalse(driver.isAvailable());
    }

    @Test void testFailedCompensationKeepsReleaseStateAndPreservesBothFailures() {
        DriverRepository drivers=new DriverRepository(false) {
            private int writes;
            @Override public void saveDriver(Driver driver) {
                if(++writes==2)throw new IllegalStateException("compensation failed");
                super.saveDriver(driver);
            }
        };
        Driver canonical=drivers.findById(1);canonical.setAvailable(false);
        Driver assigned=DriverRepository.copyDriver(canonical);
        Order order=StandardOrder.restoreFromDatabase(100,null,null,List.of(),20,3,"Nablus",assigned,25,false,OrderStatus.PENDING);
        OrderStorage storage=mock(OrderStorage.class);when(storage.findById(100)).thenReturn(order);
        IllegalStateException problem=new IllegalStateException("save failed");doThrow(problem).when(storage).saveOrder(any());
        assertSame(problem,assertThrows(IllegalStateException.class,()->new OrderService(storage,drivers).cancelOrder(100)));
        assertEquals(1,problem.getSuppressed().length);
        assertEquals("compensation failed",problem.getSuppressed()[0].getMessage());
        assertTrue(assigned.isAvailable());assertTrue(canonical.isAvailable());
        assertEquals(OrderStatus.PENDING,order.getOrderStatus());
    }
}
