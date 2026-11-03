package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.BicycleDriver;
import org.example.fooddelivery.domain.CarDriver;
import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.ElectricVehicleDriver;
import org.example.fooddelivery.domain.MotorcycleDriver;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

public class DriverRepository {
    private static final List<Driver> sharedDrivers = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<Driver> driverList;

    public DriverRepository() { this(true); }

    public DriverRepository(boolean useShared) {
        driverList = useShared ? sharedDrivers : new java.util.concurrent.CopyOnWriteArrayList<>();
        if (DatabaseConnection.isConfigured() || !driverList.isEmpty()) return;
        synchronized (driverList) {
            if (DatabaseConnection.isConfigured() || !driverList.isEmpty()) return;
            driverList.add(new BicycleDriver(1, "Adam", 4.0, 10.0, 5.0));
            driverList.add(new MotorcycleDriver(2, "Laith", 6.0, 9.0, 15.0));
            driverList.add(new CarDriver(3, "Qais", 7.0, 11.0, 20));
            driverList.add(new ElectricVehicleDriver(4, "Omar", 8.0, 12.0, 80.0, 100.0));
        }
    }

    public List<Driver> getAllDrivers() {
        return new ArrayList<>(driverList);
    }

    public void syncFromDatabase() {
        if (!DatabaseConnection.isConfigured()) return;
        String sql = "SELECT driver_id, driver_name, is_available, distance, eta_minutes, driver_type, " +
                "max_delivery_distance_km, max_order_items, battery_percentage, max_range_km " +
                "FROM drivers ORDER BY driver_id";
        List<Driver> loaded = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                int id = rs.getInt("driver_id");
                String name = rs.getString("driver_name");
                boolean available = rs.getBoolean("is_available");
                double distance = rs.getDouble("distance");
                double eta = rs.getDouble("eta_minutes");
                String type = rs.getString("driver_type");
                Driver d;
                if ("BICYCLE".equalsIgnoreCase(type)) {
                    double maxDist = rs.getDouble("max_delivery_distance_km");
                    d = new BicycleDriver(id, name, distance, eta, rs.wasNull() || maxDist <= 0 ? 5.0 : maxDist);
                } else if ("MOTORCYCLE".equalsIgnoreCase(type)) {
                    double maxDist = rs.getDouble("max_delivery_distance_km");
                    d = new MotorcycleDriver(id, name, distance, eta, rs.wasNull() || maxDist <= 0 ? 15.0 : maxDist);
                } else if ("CAR".equalsIgnoreCase(type)) {
                    int maxItems = rs.getInt("max_order_items");
                    d = new CarDriver(id, name, distance, eta, rs.wasNull() || maxItems <= 0 ? 20 : maxItems);
                } else if ("EV".equalsIgnoreCase(type) || "ELECTRIC".equalsIgnoreCase(type)) {
                    double battery = rs.getDouble("battery_percentage");
                    if (rs.wasNull() || battery < 0 || battery > 100) battery = 0.0;
                    double range = rs.getDouble("max_range_km");
                    if (rs.wasNull() || range <= 0) range = 100.0;
                    d = new ElectricVehicleDriver(id, name, distance, eta, battery, range);
                } else {
                    d = new Driver(id, name, distance, eta);
                }
                d.setAvailable(available);
                loaded.add(d);
            }
            driverList.clear();
            driverList.addAll(loaded);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load drivers.", e);
        }
    }

    public Driver findById(int driverId) {
        for (Driver d : driverList) {
            if (d.getDriverID() == driverId) {
                return d;
            }
        }
        return null;
    }

    public void saveDriver(Driver driver) {
        if (driver == null) return;
        validateDriver(driver);

        String sql = "INSERT INTO drivers (driver_id, driver_name, is_available, distance, eta_minutes, " +
                "driver_type, max_delivery_distance_km, max_order_items, battery_percentage, max_range_km) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) " +
                "ON CONFLICT (driver_id) DO UPDATE SET " +
                "driver_name = EXCLUDED.driver_name, is_available = EXCLUDED.is_available, " +
                "distance = EXCLUDED.distance, eta_minutes = EXCLUDED.eta_minutes, " +
                "driver_type = EXCLUDED.driver_type, max_delivery_distance_km = EXCLUDED.max_delivery_distance_km, " +
                "max_order_items = EXCLUDED.max_order_items, battery_percentage = EXCLUDED.battery_percentage, " +
                "max_range_km = EXCLUDED.max_range_km";
        if (DatabaseConnection.isConfigured()) {
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setInt(1, driver.getDriverID());
                stmt.setString(2, driver.getDriverName());
                stmt.setBoolean(3, driver.isAvailable());
                stmt.setDouble(4, driver.getDistance());
                stmt.setDouble(5, driver.getEtaMinutes());
                if (driver instanceof BicycleDriver bd) {
                    stmt.setString(6, "BICYCLE");
                    stmt.setDouble(7, bd.getMaxDeliveryDistanceKm());
                    stmt.setNull(8, Types.INTEGER);
                    stmt.setNull(9, Types.DOUBLE);
                    stmt.setNull(10, Types.DOUBLE);
                } else if (driver instanceof MotorcycleDriver md) {
                    stmt.setString(6, "MOTORCYCLE");
                    stmt.setDouble(7, md.getMaxDeliveryDistanceKm());
                    stmt.setNull(8, Types.INTEGER);
                    stmt.setNull(9, Types.DOUBLE);
                    stmt.setNull(10, Types.DOUBLE);
                } else if (driver instanceof CarDriver cd) {
                    stmt.setString(6, "CAR");
                    stmt.setNull(7, Types.DOUBLE);
                    stmt.setInt(8, cd.getMaxOrderItems());
                    stmt.setNull(9, Types.DOUBLE);
                    stmt.setNull(10, Types.DOUBLE);
                } else if (driver instanceof ElectricVehicleDriver ev) {
                    stmt.setString(6, "EV");
                    stmt.setNull(7, Types.DOUBLE);
                    stmt.setNull(8, Types.INTEGER);
                    stmt.setDouble(9, ev.getBatteryPercentage());
                    stmt.setDouble(10, ev.getMaxRangeKm());
                } else {
                    stmt.setString(6, "STANDARD");
                    stmt.setNull(7, Types.DOUBLE);
                    stmt.setNull(8, Types.INTEGER);
                    stmt.setNull(9, Types.DOUBLE);
                    stmt.setNull(10, Types.DOUBLE);
                }
                stmt.executeUpdate();
            } catch (SQLException e) {
                throw new IllegalStateException("Could not save driver.", e);
            }
        }

        boolean updated = false;
        for (int i = 0; i < driverList.size(); i++) {
            if (driverList.get(i).getDriverID() == driver.getDriverID()) {
                driverList.set(i, driver);
                updated = true;
                break;
            }
        }
        if (!updated) {
            driverList.add(driver);
        }
    }
    private static void validateDriver(Driver driver) {
        Driver.validateData(driver.getDriverID(), driver.getDriverName(),
                driver.getDistance(), driver.getEtaMinutes());

        if (driver instanceof BicycleDriver bd) {
            validatePositiveLimit(bd.getMaxDeliveryDistanceKm(), "Maximum delivery distance");
        } else if (driver instanceof MotorcycleDriver md) {
            validatePositiveLimit(md.getMaxDeliveryDistanceKm(), "Maximum delivery distance");
        } else if (driver instanceof CarDriver cd) {
            if (cd.getMaxOrderItems() <= 0) {
                throw new IllegalArgumentException("Maximum order items must be positive");
            }
        } else if (driver instanceof ElectricVehicleDriver ev) {
            double battery = ev.getBatteryPercentage();
            if (!Double.isFinite(battery) || battery < 0 || battery > 100) {
                throw new IllegalArgumentException("Invalid battery percentage");
            }
            validatePositiveLimit(ev.getMaxRangeKm(), "Maximum range");
        }
    }

    private static void validatePositiveLimit(double value, String field) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive and finite");
        }
    }
}
