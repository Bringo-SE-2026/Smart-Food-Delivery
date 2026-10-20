package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.service.observer.OrderObserver;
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
        for (OrderObserver observer : observers) {
            observer.update(order);
        }
    }

    public void assignDriver(Order order) {
        if (order == null) {
            throw new IllegalArgumentException("Order cannot be null");
        }
        if (order.getDriver() != null) {
            throw new IllegalStateException("Order already has a driver");
        }
        List<Driver> eligibleDrivers = new ArrayList<>();
        for (Driver driver : driverRepository.getAllDrivers()) {
            if (driver.isAvailable() && driver.canDeliver(order)) {
                eligibleDrivers.add(driver);
            }
        }
        Driver driver = driverSelectionStrategy.selectDriver(eligibleDrivers);
        if (driver == null) {
            throw new IllegalStateException("No eligible drivers available");
        }
        driver.setAvailable(false);
        order.setDriver(driver);

        notifyObservers(order);
    }

    public void setDriverSelectionStrategy(DriverSelectionStrategy driverSelectionStrategy) {
        this.driverSelectionStrategy = driverSelectionStrategy;
    }
}