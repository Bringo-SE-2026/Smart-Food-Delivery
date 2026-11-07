package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.domain.OrderStatus;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.service.observer.OrderObserver;
import org.example.fooddelivery.service.observer.DurableOrderObserver;
import org.example.fooddelivery.service.strategy.DriverSelectionStrategy;

import java.util.ArrayList;
import java.util.List;

public class DeliveryService {
    private final DriverRepository driverRepository;
    private DriverSelectionStrategy driverSelectionStrategy;
    private final List<OrderObserver> observers = new ArrayList<>();

    public DeliveryService(DriverRepository driverRepository, DriverSelectionStrategy driverSelectionStrategy) {
        this.driverRepository = driverRepository;
        this.driverSelectionStrategy = driverSelectionStrategy;
    }

    public void addObserver(OrderObserver observer) {
        if (observer != null) {
            this.observers.add(observer);
        }
    }

    private void notifyObservers(Order order) {
        notifyObservers(order, false);
    }

    private void notifyObservers(Order order, boolean persisted) {
        for (OrderObserver observer : observers) {
            if (persisted && observer instanceof DurableOrderObserver) continue;
            try { observer.update(order); }
            catch (RuntimeException failure) {
                java.util.logging.Logger.getLogger(DeliveryService.class.getName())
                        .log(java.util.logging.Level.WARNING, "Driver notification failed ({0})", failure.getClass().getName());
            }
        }
    }

    public void assignDriver(Order order) {
        synchronized (DriverRepository.class) {
            reserveDriver(order, this.driverSelectionStrategy);
            notifyObservers(order);
        }
    }

    public Driver reserveDriver(Order order, DriverSelectionStrategy strategyOverride) {
        synchronized (DriverRepository.class) {
            Driver driver = selectEligibleDriver(order, strategyOverride);
            driver.setAvailable(false);
            Driver canonical = driverRepository.findById(driver.getDriverID());
            if (canonical != null && canonical != driver) {
                canonical.setAvailable(false);
            }
            order.setDriver(driver);
            return driver;
        }
    }

    public Driver selectEligibleDriver(Order order, DriverSelectionStrategy strategyOverride) {
        synchronized (DriverRepository.class) {
            if (order == null) {
                throw new IllegalArgumentException("Order cannot be null");
            }
            if (order.getOrderStatus() == OrderStatus.DELIVERED || order.getOrderStatus() == OrderStatus.CANCELLED) {
                throw new IllegalStateException("Cannot assign driver to a delivered or cancelled order");
            }
            if (order.getDriver() != null) {
                throw new IllegalStateException("Order already has a driver");
            }
            DriverSelectionStrategy effectiveStrategy =
                    strategyOverride != null ? strategyOverride : this.driverSelectionStrategy;
            if (effectiveStrategy == null) {
                throw new IllegalStateException("No driver selection strategy configured");
            }
            if (strategyOverride != null) {
                this.driverSelectionStrategy = strategyOverride;
            }
            List<Driver> eligibleDrivers = new ArrayList<>();
            for (Driver driver : driverRepository.getAllDrivers()) {
                if (driver != null && driver.isAvailable() && driver.canDeliver(order)) {
                    eligibleDrivers.add(driver);
                }
            }
            Driver driver = effectiveStrategy.selectDriver(eligibleDrivers);
            if (driver == null) {
                throw new IllegalStateException("No eligible drivers available");
            }
            return driver;
        }
    }

    public void notifyDriverAssigned(Order order) {
        notifyObservers(order, true);
    }

    public void setDriverSelectionStrategy(DriverSelectionStrategy driverSelectionStrategy) {
        this.driverSelectionStrategy = driverSelectionStrategy;
    }
}