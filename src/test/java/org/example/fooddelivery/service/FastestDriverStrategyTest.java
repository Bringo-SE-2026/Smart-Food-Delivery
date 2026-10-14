package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.service.strategy.FastestDriverStrategy;
import org.example.fooddelivery.service.strategy.NearestDriverStrategy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

public class FastestDriverStrategyTest {
    @Test
    void testEmptyDriverList()
    {
        List<Driver> driverList=new ArrayList<>();
        FastestDriverStrategy fasterDriverStrategy=new FastestDriverStrategy();

        Driver driver=fasterDriverStrategy.selectDriver(driverList);

        assertNull(driver);
    }
    @Test
    void testNoAvailableDrivers()
    {
        List<Driver>driverList=new ArrayList<>();
        Driver driver1=new Driver(1,"Adam",4.0,10);
        Driver driver2=new Driver(2,"Laith",6.0,9);
        driver1.setAvailable(false);
        driver2.setAvailable(false);
        driverList.add(driver1);
        driverList.add(driver2);

        FastestDriverStrategy fasterDriverStrategy=new FastestDriverStrategy();
        Driver driver=fasterDriverStrategy.selectDriver(driverList);;

        assertNull(driver);
    }
    @Test
    void testSelectsAvailableDriverNotFirstInList()
    {
        List<Driver>driverList=new ArrayList<>();
        Driver driver1=new Driver(1,"Adam",4.0,10);
        Driver driver2=new Driver(2,"Laith",6.0,9);
        Driver driver3=new Driver(3,"Qais",5.0,7);
        Driver driver4 = new Driver(4, "Omar", 2.0, 8);
        driver1.setAvailable(false);
        driver2.setAvailable(true);
        driver3.setAvailable(true);
        driver4.setAvailable(false);
        driverList.add(driver1);
        driverList.add(driver2);
        driverList.add(driver4);
        driverList.add(driver3);

        FastestDriverStrategy fasterDriverStrategy=new FastestDriverStrategy();
        Driver driver=fasterDriverStrategy.selectDriver(driverList);;

        assertSame(driver3,driver);
    }
}
