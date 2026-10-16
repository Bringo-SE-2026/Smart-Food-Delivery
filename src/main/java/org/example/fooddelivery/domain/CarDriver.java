package org.example.fooddelivery.domain;

public class CarDriver extends Driver{
    private int maxOrderItems;

    public CarDriver()
    {
        super();
    }

    public CarDriver(int driverID, String driverName, double distance,
                     double etaMinutes, int maxOrderItems) {

        super(driverID, driverName, distance, etaMinutes);

        if (maxOrderItems <= 0)
        {
            throw new IllegalArgumentException("Maximum order items must be positive");
        }
        this.maxOrderItems = maxOrderItems;
    }

    public int getMaxOrderItems() {
        return maxOrderItems;
    }
    @Override
    public boolean canDeliver(Order order)
    {
        return(super.canDeliver(order)&&order.getTotalItemQuantity()>0
                &&order.getTotalItemQuantity()<=maxOrderItems);
    }

}
