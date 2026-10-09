package org.example.fooddelivery.persistence;
import org.example.fooddelivery.domain.Driver;

import java.util.ArrayList;
import java.util.List;


public class DriverRepository {
    private List <Driver> driverList=new ArrayList<>();
    public DriverRepository()
    {
        Driver driver1=new Driver(1,"Adam",4.0,10);
        Driver driver2=new Driver(2,"Laith",6.0,9);
        driverList.add(driver1);
        driverList.add(driver2);
    }

    public List<Driver> getAllDrivers() {
        return new ArrayList<>(driverList);
    }
}
