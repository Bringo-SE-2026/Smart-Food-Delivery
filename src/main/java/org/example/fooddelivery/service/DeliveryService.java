package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.Order;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.service.strategy.DriverSelectionStrategy;

public class DeliveryService {
    private DriverRepository driverRepository;
    private DriverSelectionStrategy driverSelectionStrategy;

    public DeliveryService(DriverRepository driverRepository, DriverSelectionStrategy driverSelectionStrategy)
    {
        this.driverRepository=driverRepository;
        this.driverSelectionStrategy=driverSelectionStrategy;
    }
    public void assignDriver(Order order)
    {
        if(order.getDriver()!=null)
        {
            throw new IllegalStateException("Order already has a driver");
        }
        Driver driver=driverSelectionStrategy.selectDriver(driverRepository.getAllDrivers());
        if(driver==null)
        {
            throw new IllegalStateException("No available drivers");
        }
        driver.setAvailable(false);
        order.setDriver(driver);
    }

}




















































