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
        validateData(driverID, driverName, distance, etaMinutes);
        this.driverID=driverID;
        this.driverName=driverName;
        this.isAvailable=true;
        this.distance=distance;
        this.etaMinutes = etaMinutes;
    }
    public static void validateData(int driverID, String driverName, double distance, double etaMinutes) {
        validateId(driverID);
        validateName(driverName);
        validateMetric(distance, "Driver distance");
        validateMetric(etaMinutes, "Driver ETA");
    }

    private static void validateId(int driverID) {
        if (driverID <= 0) throw new IllegalArgumentException("Driver ID must be positive.");
    }

    private static void validateName(String driverName) {
        if (driverName == null || driverName.isBlank()) {
            throw new IllegalArgumentException("Driver name must not be blank.");
        }
    }

    private static void validateMetric(double value, String field) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(field + " must be finite and non-negative.");
        }
    }

    public int getDriverID() {
        return driverID;
    }
    public void setDriverID(int driverID) {
        validateId(driverID);
        this.driverID = driverID;
    }
    public void setDriverName(String driverName) {
        validateName(driverName);
        this.driverName = driverName;
    }
    public void setDistance(double distance) {
        validateMetric(distance, "Driver distance");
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
        validateMetric(etaMinutes, "Driver ETA");
        this.etaMinutes = etaMinutes;
    }
    public boolean canDeliver(Order order) {
        return order != null && Double.isFinite(order.getDeliveryDistance()) && order.getDeliveryDistance() > 0;
    }
}
