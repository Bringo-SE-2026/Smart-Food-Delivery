package org.example.fooddelivery.domain;

public class Driver {
    private int driverID;
    private String driverName;
    private boolean isAvailable;
    private double distance;
    private double etaMinutes;

    public Driver(){

    }

    public Driver(int driverID,String driverName,double distance,double etaMinutes){
        this.driverID=driverID;
        this.driverName=driverName;
        this.isAvailable=true;
        this.distance=distance;
        this.etaMinutes = etaMinutes;
    }

    public int getDriverID() {
        return driverID;
    }
    public void setDriverID(int driverID) {
        this.driverID = driverID;
    }
    public void setDriverName(String driverName) {
        this.driverName = driverName;
    }
    public void setDistance(double distance) {
        this.distance = distance;
    }

    public double getDistance() {
        return distance;
    }

    public double getEtaMinutes() {
        return etaMinutes;
    }

    public String getDriverName() {
        return driverName;
    }

    public boolean isAvailable() {
        return isAvailable;
    }

    public void setAvailable(boolean available) {
        isAvailable = available;
    }

    public void setEtaMinutes(double etaMinutes) {
        this.etaMinutes = etaMinutes;
    }
    public boolean canDeliver(Order order) {
        return order != null && Double.isFinite(order.getDeliveryDistance()) && order.getDeliveryDistance() > 0;
    }
}
