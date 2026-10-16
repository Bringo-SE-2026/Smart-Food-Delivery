package org.example.fooddelivery.domain;

public class ElectricVehicleDriver extends Driver{
    private double batteryPercentage;
    private double maxRangeKm;

    public ElectricVehicleDriver() {
        super();
    }

    public ElectricVehicleDriver(int driverID, String driverName, double distance,
                                 double etaMinutes, double batteryPercentage, double maxRangeKm) {

        super(driverID, driverName, distance, etaMinutes);

        if (!Double.isFinite(batteryPercentage) || batteryPercentage < 0 || batteryPercentage > 100) {
            throw new IllegalArgumentException("Invalid battery percentage");
        }

        if (!Double.isFinite(maxRangeKm) || maxRangeKm <= 0) {
            throw new IllegalArgumentException("Invalid maximum range");
        }

        this.batteryPercentage = batteryPercentage;
        this.maxRangeKm = maxRangeKm;
    }

    public double getBatteryPercentage() {
        return batteryPercentage;
    }

    public double getMaxRangeKm() {
        return maxRangeKm;
    }
    @Override
    public boolean canDeliver(Order order) {
        double remainingRange = maxRangeKm * (batteryPercentage / 100.0);
        return (super.canDeliver(order)&&order.getDeliveryDistance()<=remainingRange);
    }
}
