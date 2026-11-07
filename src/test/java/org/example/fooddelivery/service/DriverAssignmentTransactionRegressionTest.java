package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DriverAssignmentTransactionRegressionTest {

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
    void testFailedAssignmentRollsBackDriverAndSuppressesNotification() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        User manager = new User("Raneem", "1234r", Role.Manger);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        Order activeOrder = orderRepo.findById(1);
        assertNotNull(activeOrder);
        OrderRepository failingOrderRepo = new OrderRepository(false) {
            @Override
            public void saveOrder(Order order) {
                throw new IllegalStateException("Simulated order DB save failure");
            }
        };
        ManagerServices failingManagerServices = new ManagerServices(restRepo, failingOrderRepo, driverRepo, userRepo);
        AtomicBoolean notifiedOnFailure = new AtomicBoolean(false);
        failingManagerServices.delivery().addObserver(o -> notifiedOnFailure.set(true));

        assertThrows(IllegalStateException.class,
                () -> failingManagerServices.assignDriver(manager, 1, new NearestDriverStrategy()));
        assertFalse(notifiedOnFailure.get(), "Observer must not be notified when order save fails");
        assertNull(failingOrderRepo.findById(1).getDriver(), "Order must not keep driver when save fails");
        for (Driver d : driverRepo.getAllDrivers()) {
            assertTrue(d.isAvailable(), "Driver must be rolled back to available when order save fails");
        }
    }

    @Test
    void testConcurrentSingleDriverReservationAndCancellationRelease() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        OrderRepository orderRepo = OrderRepository.createIsolated();
        DriverRepository driverRepo = DriverRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        User manager = new User("Raneem", "1234r", Role.Manger);
        User customer = new User("Nbogh", "124124.g", Role.Customer);

        DriverRepository singleDriverRepo = DriverRepository.createIsolated();
        List<Driver> allDrivers = singleDriverRepo.getAllDrivers();
        for (int i = 1; i < allDrivers.size(); i++) {
            allDrivers.get(i).setAvailable(false);
            singleDriverRepo.saveDriver(allDrivers.get(i));
        }
        Restaurant r = restRepo.findById(1);
        MenuItem item = r.getMenu().get(0);
        Order o1 = new StandardOrder(101, customer, r, List.of(new OrderItem(item, 1)), 20.0, 3.0, "Nablus");
        Order o2 = new StandardOrder(102, customer, r, List.of(new OrderItem(item, 1)), 20.0, 3.0, "Nablus");
        orderRepo.saveOrder(o1);
        orderRepo.saveOrder(o2);

        ManagerServices managerServices = new ManagerServices(restRepo, orderRepo, singleDriverRepo, userRepo);
        java.util.concurrent.CountDownLatch startLatch = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger successCount = new java.util.concurrent.atomic.AtomicInteger(0);
        Runnable task1 = () -> {
            try {
                startLatch.await();
                managerServices.assignDriver(manager, 101, new NearestDriverStrategy());
                successCount.incrementAndGet();
            } catch (Exception ignored) {
            }
        };
        Runnable task2 = () -> {
            try {
                startLatch.await();
                managerServices.assignDriver(manager, 102, new NearestDriverStrategy());
                successCount.incrementAndGet();
            } catch (Exception ignored) {
            }
        };
        Thread t1 = new Thread(task1);
        Thread t2 = new Thread(task2);
        t1.start();
        t2.start();
        startLatch.countDown();
        t1.join();
        t2.join();
        assertEquals(1, successCount.get(), "Exactly one concurrent order should reserve the single available driver");

        Order paidPending = new StandardOrder(103, customer, r, List.of(new OrderItem(item, 1)), 20.0, 3.0, "Nablus");
        paidPending.setPaid(true);
        orderRepo.saveOrder(paidPending);
        assertThrows(IllegalStateException.class,
                () -> managerServices.orders().updateOrderStatus(103, OrderStatus.CANCELLED));

        Order unpaidWithDriver = (o1.getDriver() != null) ? o1 : o2;
        Driver assignedDriver = unpaidWithDriver.getDriver();
        assertNotNull(assignedDriver);
        assertFalse(assignedDriver.isAvailable());
        managerServices.orders().updateOrderStatus(unpaidWithDriver.getOrderID(), OrderStatus.CANCELLED);
        assertTrue(assignedDriver.isAvailable(), "updateOrderStatus(id, CANCELLED) must release the assigned driver");
        assertTrue(singleDriverRepo.findById(assignedDriver.getDriverID()).isAvailable());
    }

    @Test
    void testFailedCompensatingReleaseKeepsMemoryConsistentWithPersistedBusyDriver() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        User manager = new User("Raneem", "1234r", Role.Manger);

        DriverRepository failingRecoveryDriverRepo = new DriverRepository(false) {
            private int saveCalls = 0;

            @Override
            public void saveDriver(Driver driver) {
                saveCalls++;
                if (saveCalls == 1) {
                    super.saveDriver(driver);
                } else {
                    throw new IllegalStateException("Simulated compensating driver release failure");
                }
            }
        };
        OrderRepository failingOrderRepo = new OrderRepository(false) {
            @Override
            public void saveOrder(Order order) {
                throw new IllegalStateException("Simulated order save failure");
            }
        };
        ManagerServices recoveryTestServices = new ManagerServices(
                restRepo, failingOrderRepo, failingRecoveryDriverRepo, userRepo);
        AtomicBoolean notified = new AtomicBoolean(false);
        recoveryTestServices.delivery().addObserver(o -> notified.set(true));

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> recoveryTestServices.assignDriver(manager, 1, new NearestDriverStrategy()));
        assertEquals(1, thrown.getSuppressed().length);
        assertFalse(notified.get(), "No notification should be sent on failed save");
        assertNull(failingOrderRepo.findById(1).getDriver());
        assertFalse(failingRecoveryDriverRepo.findById(1).isAvailable(),
                "Memory must stay consistent with persisted busy state when compensating release fails");
    }

    @Test
    void testJdbcReservationConflictRollsBackWithoutOrderOrNotification() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        User manager = new User("Raneem", "1234r", Role.Manger);
        OrderRepository txOrderRepo = spy(OrderRepository.createIsolated());
        DriverRepository txDriverRepo = spy(DriverRepository.createIsolated());
        doNothing().when(txOrderRepo).syncFromDatabase();
        doNothing().when(txDriverRepo).syncFromDatabase();
        ManagerServices txManagerServices = new ManagerServices(restRepo, txOrderRepo, txDriverRepo, userRepo);
        java.util.concurrent.atomic.AtomicInteger txNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        txManagerServices.delivery().addObserver(o -> txNotifications.incrementAndGet());

        Connection conn = mock(Connection.class);
        PreparedStatement driverStmt = mock(PreparedStatement.class);
        PreparedStatement orderStmt = mock(PreparedStatement.class);
        PreparedStatement itemStmt = mock(PreparedStatement.class);

        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.startsWith("INSERT INTO drivers")) return driverStmt;
            if (sql.startsWith("UPDATE orders SET driver_id")) return orderStmt;
            if (sql.startsWith("INSERT INTO orders")) return orderStmt;
            return itemStmt;
        });
        DatabaseConnection.setConnectionSupplier(() -> conn);

        when(driverStmt.executeUpdate()).thenReturn(0);
        assertThrows(IllegalStateException.class,
                () -> txManagerServices.assignDriver(manager, 1, new NearestDriverStrategy()));
        verify(conn, atLeastOnce()).rollback();
        assertEquals(0, txNotifications.get());
        assertTrue(txDriverRepo.findById(1).isAvailable(), "Driver must remain available in memory after DB rollback");
        assertNull(txOrderRepo.findById(1).getDriver());
    }

    @Test
    void testJdbcOrderWriteFailureRollsBackDriverAndOrder() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        User manager = new User("Raneem", "1234r", Role.Manger);
        OrderRepository txOrderRepo = spy(OrderRepository.createIsolated());
        DriverRepository txDriverRepo = spy(DriverRepository.createIsolated());
        doNothing().when(txOrderRepo).syncFromDatabase();
        doNothing().when(txDriverRepo).syncFromDatabase();
        ManagerServices txManagerServices = new ManagerServices(restRepo, txOrderRepo, txDriverRepo, userRepo);
        java.util.concurrent.atomic.AtomicInteger txNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        txManagerServices.delivery().addObserver(o -> txNotifications.incrementAndGet());

        Connection conn = mock(Connection.class);
        PreparedStatement driverStmt = mock(PreparedStatement.class);
        PreparedStatement orderStmt = mock(PreparedStatement.class);
        PreparedStatement itemStmt = mock(PreparedStatement.class);

        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.startsWith("INSERT INTO drivers")) return driverStmt;
            if (sql.startsWith("UPDATE orders SET driver_id")) return orderStmt;
            if (sql.startsWith("INSERT INTO orders")) return orderStmt;
            return itemStmt;
        });

        DatabaseConnection.setConnectionSupplier(() -> conn);
        reset(conn, driverStmt, orderStmt, itemStmt);
        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.startsWith("INSERT INTO drivers")) return driverStmt;
            if (sql.startsWith("UPDATE orders SET driver_id")) return orderStmt;
            if (sql.startsWith("INSERT INTO orders")) return orderStmt;
            return itemStmt;
        });
        when(driverStmt.executeUpdate()).thenReturn(1);
        when(orderStmt.executeUpdate()).thenThrow(new SQLException("Order table write error"));

        assertThrows(IllegalStateException.class,
                () -> txManagerServices.assignDriver(manager, 1, new NearestDriverStrategy()));
        verify(conn, times(1)).rollback();
        verify(conn, never()).commit();
        assertEquals(0, txNotifications.get());
        assertTrue(txDriverRepo.findById(1).isAvailable(), "Driver must remain available in memory after transaction rollback");
        assertNull(txOrderRepo.findById(1).getDriver());
    }

    @Test
    void testJdbcAssignmentCommitsBeforePublishingNotification() throws Exception {
        RestaurantRepository restRepo = RestaurantRepository.createIsolated();
        UserRepository userRepo = UserRepository.createIsolated();
        User manager = new User("Raneem", "1234r", Role.Manger);
        OrderRepository txOrderRepo = spy(OrderRepository.createIsolated());
        DriverRepository txDriverRepo = spy(DriverRepository.createIsolated());
        doNothing().when(txOrderRepo).syncFromDatabase();
        doNothing().when(txDriverRepo).syncFromDatabase();
        ManagerServices txManagerServices = new ManagerServices(restRepo, txOrderRepo, txDriverRepo, userRepo);
        java.util.concurrent.atomic.AtomicInteger txNotifications = new java.util.concurrent.atomic.AtomicInteger(0);
        txManagerServices.delivery().addObserver(o -> txNotifications.incrementAndGet());

        Connection conn = mock(Connection.class);
        PreparedStatement driverStmt = mock(PreparedStatement.class);
        PreparedStatement orderStmt = mock(PreparedStatement.class);
        PreparedStatement itemStmt = mock(PreparedStatement.class);

        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.startsWith("INSERT INTO drivers")) return driverStmt;
            if (sql.startsWith("UPDATE orders SET driver_id")) return orderStmt;
            if (sql.startsWith("INSERT INTO orders")) return orderStmt;
            return itemStmt;
        });

        DatabaseConnection.setConnectionSupplier(() -> conn);
        reset(conn, driverStmt, orderStmt, itemStmt);
        when(conn.prepareStatement(anyString())).thenAnswer(inv -> {
            String sql = inv.getArgument(0);
            if (sql.startsWith("INSERT INTO drivers")) return driverStmt;
            if (sql.startsWith("UPDATE orders SET driver_id")) return orderStmt;
            if (sql.startsWith("INSERT INTO orders")) return orderStmt;
            return itemStmt;
        });
        when(driverStmt.executeUpdate()).thenReturn(1);
        when(orderStmt.executeUpdate()).thenReturn(1);
        when(itemStmt.executeBatch()).thenReturn(new int[]{1});
        when(itemStmt.executeUpdate()).thenReturn(1);

        Order assigned = txManagerServices.assignDriver(manager, 1, new NearestDriverStrategy());
        verify(conn, times(1)).commit();
        assertNotNull(assigned.getDriver());
        assertFalse(txDriverRepo.findById(assigned.getDriver().getDriverID()).isAvailable());
        assertEquals(1, txNotifications.get(), "Notification must be published once after successful commit");

        DatabaseConnection.resetConnectionState();
    }
}