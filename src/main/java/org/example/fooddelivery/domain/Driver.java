package org.example.fooddelivery.domain;

public class Driver {
    private int driverID;
    private String driverName;
    private boolean isAvailable;
    private double distance;
    private double etaMinutes;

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
}
