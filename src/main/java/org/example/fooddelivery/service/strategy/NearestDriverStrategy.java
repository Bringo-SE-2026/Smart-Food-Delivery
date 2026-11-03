package org.example.fooddelivery.service.strategy;

import org.example.fooddelivery.domain.Driver;

import java.util.List;

public class NearestDriverStrategy implements DriverSelectionStrategy{
    @Override
    public Driver selectDriver(List<Driver> driverList) {
        if (driverList == null || driverList.isEmpty()) {
            return null;
        }

        Driver nearestDriver = null;
        for (Driver driver : driverList) {
            if (driver != null && driver.isAvailable()
                    && Double.isFinite(driver.getDistance())
                    && driver.getDistance() >= 0) {
                if (nearestDriver == null
                        || driver.getDistance() < nearestDriver.getDistance()) {
                    nearestDriver = driver;
                }
            }
        }
        return nearestDriver;
    }
}
