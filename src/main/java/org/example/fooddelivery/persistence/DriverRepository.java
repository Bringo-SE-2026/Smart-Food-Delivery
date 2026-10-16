package org.example.fooddelivery.persistence;
import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.BicycleDriver;
import org.example.fooddelivery.domain.CarDriver;
import org.example.fooddelivery.domain.ElectricVehicleDriver;
import org.example.fooddelivery.domain.MotorcycleDriver;

import java.util.ArrayList;
import java.util.List;


public class DriverRepository {
    private List <Driver> driverList=new ArrayList<>();
    public DriverRepository()
    {
        driverList.add(new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0));
        driverList.add(new MotorcycleDriver(2, "Laith", 6.0, 9.0, 15.0));
        driverList.add(new CarDriver(3, "Qais", 7.0, 11.0, 20));
        driverList.add(new ElectricVehicleDriver(4, "Omar", 8.0, 12.0, 80.0, 100.0));
    }

    public List<Driver> getAllDrivers() {
        return new ArrayList<>(driverList);
    }
}
