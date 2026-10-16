package org.example.fooddelivery.domain;

public class MotorcycleDriver extends Driver{
    private double maxDeliveryDistanceKm;

    public MotorcycleDriver()
    {
        super();
    }

    public MotorcycleDriver(int driverID, String driverName, double distance,
                            double etaMinutes, double maxDeliveryDistanceKm) {

        super(driverID, driverName, distance, etaMinutes);

        if (!Double.isFinite(maxDeliveryDistanceKm) || maxDeliveryDistanceKm <= 0)
        {
            throw new IllegalArgumentException("Maximum delivery distance must be positive and finite");
        }
        this.maxDeliveryDistanceKm = maxDeliveryDistanceKm;
    }

    public double getMaxDeliveryDistanceKm() {
        return maxDeliveryDistanceKm;
    }

    @Override
    public boolean canDeliver(Order order)
    {
        return (super.canDeliver(order)&&order.getDeliveryDistance()<=maxDeliveryDistanceKm);
    }
}
