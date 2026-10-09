package org.example.fooddelivery.service.strategy;
import org.example.fooddelivery.domain.Driver;
import java.util.List;

public interface DriverSelectionStrategy {
    Driver selectDriver(List<Driver>driverList);
}
