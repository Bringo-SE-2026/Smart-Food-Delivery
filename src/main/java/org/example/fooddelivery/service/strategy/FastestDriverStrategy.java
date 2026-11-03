package org.example.fooddelivery.service.strategy;

import org.example.fooddelivery.domain.Driver;

import java.util.List;

public class FastestDriverStrategy implements DriverSelectionStrategy{
    @Override
    public Driver selectDriver(List<Driver> driverList)
    {
        if(driverList == null || driverList.isEmpty())
            return null;
        Driver fasterDriver=null;

        for (Driver driver : driverList) {
            if (driver != null && driver.isAvailable()
                    && Double.isFinite(driver.getEtaMinutes())
                    && driver.getEtaMinutes() >= 0) {
                if (fasterDriver == null
                        || driver.getEtaMinutes() < fasterDriver.getEtaMinutes()) {
                    fasterDriver = driver;
                }
            }
        }
        return fasterDriver;
    }
}
