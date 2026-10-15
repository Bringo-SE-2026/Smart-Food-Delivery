package org.example.fooddelivery.service.strategy;

import org.example.fooddelivery.domain.Driver;

import java.util.List;

public class NearestDriverStrategy implements DriverSelectionStrategy{
    @Override
    public Driver selectDriver(List<Driver> driverList)
    {
        if(driverList == null || driverList.isEmpty())
            return null;
        Driver nearestDriver=null;
        int firstIndex =0;
        for(int i=0;i< driverList.size();i++)
        {
            if(driverList.get(i).isAvailable())
            {
                nearestDriver=driverList.get(i);
                firstIndex =i;
                break;
            }
        }
        if(nearestDriver==null)
            return null;
        for(int i = firstIndex; i< driverList.size(); i++)
        {
            double distance=driverList.get(i).getDistance();
            if(driverList.get(i).isAvailable()&&distance<(nearestDriver.getDistance()))
            {
                nearestDriver=driverList.get(i);
            }
        }
        return nearestDriver;
    }
}
