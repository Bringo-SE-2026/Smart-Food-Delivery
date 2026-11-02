package org.example.fooddelivery.domain;

public record DriverDraft(String type, String name, boolean available, double distance, double eta,
                          double maximumDistance, int maximumItems, double battery, double range) {

    public Driver withId(int id) {
        Driver driver = switch (type == null ? "STANDARD" : type) {
            case "BICYCLE" -> new BicycleDriver(id, name, distance, eta, maximumDistance);
            case "MOTORCYCLE" -> new MotorcycleDriver(id, name, distance, eta, maximumDistance);
            case "CAR" -> new CarDriver(id, name, distance, eta, maximumItems);
            case "ELECTRIC", "EV" -> new ElectricVehicleDriver(id, name, distance, eta, battery, range);
            default -> new Driver(id, name, distance, eta);
        };
        driver.setAvailable(available);
        return driver;
    }
}