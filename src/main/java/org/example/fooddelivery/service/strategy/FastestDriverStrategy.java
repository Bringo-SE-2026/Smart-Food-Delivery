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
        int firstIndex =0;
        for(int i=0;i< driverList.size();i++)
        {
            if(driverList.get(i).isAvailable())
            {
                fasterDriver=driverList.get(i);
                firstIndex =i;
                break;
            }
        }
        if(fasterDriver==null)
            return null;
        for(int i = firstIndex; i< driverList.size(); i++)
        {
            double eta =driverList.get(i).getEtaMinutes();
            if(driverList.get(i).isAvailable()&& eta <(fasterDriver.getEtaMinutes()))
            {
                fasterDriver=driverList.get(i);
            }
        }
        return fasterDriver;
    }
}
