package org.example.fooddelivery.persistence;

import org.example.fooddelivery.domain.BicycleDriver;
import org.example.fooddelivery.domain.CarDriver;
import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.ElectricVehicleDriver;
import org.example.fooddelivery.domain.MotorcycleDriver;
import org.example.fooddelivery.domain.DriverDraft;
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
    private final boolean shared;

    public DriverRepository() { this(true); }

    public DriverRepository(boolean useShared) {
        this.shared = useShared;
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
    boolean shouldUseDatabase() {
        return shared ? DatabaseConnection.isConfigured() : DatabaseConnection.hasCustomConnectionSupplier();
    }
    public static Driver copyDriver(Driver source) {
        if (source == null) {
            return null;
        }

        Driver copy;
        if (source instanceof BicycleDriver bd) {
            copy = new BicycleDriver(
                    bd.getDriverID(), bd.getDriverName(), bd.getDistance(),
                    bd.getEtaMinutes(), bd.getMaxDeliveryDistanceKm());
        } else if (source instanceof MotorcycleDriver md) {
            copy = new MotorcycleDriver(
                    md.getDriverID(), md.getDriverName(), md.getDistance(),
                    md.getEtaMinutes(), md.getMaxDeliveryDistanceKm());
        } else if (source instanceof CarDriver cd) {
            copy = new CarDriver(
                    cd.getDriverID(), cd.getDriverName(), cd.getDistance(),
                    cd.getEtaMinutes(), cd.getMaxOrderItems());
        } else if (source instanceof ElectricVehicleDriver ev) {
            copy = new ElectricVehicleDriver(
                    ev.getDriverID(), ev.getDriverName(), ev.getDistance(),
                    ev.getEtaMinutes(), ev.getBatteryPercentage(), ev.getMaxRangeKm());
        } else {
            copy = new Driver(
                    source.getDriverID(), source.getDriverName(),
                    source.getDistance(), source.getEtaMinutes());
        }

        copy.setAvailable(source.isAvailable());
        return copy;
    }

    public List<Driver> getAllDrivers() {
        return new ArrayList<>(driverList);
    }

    public void syncFromDatabase() {
        if (!shouldUseDatabase()) {
            return;
        }

        String sql = "SELECT driver_id, driver_name, is_available, distance, eta_minutes, driver_type, " +
                "max_delivery_distance_km, max_order_items, battery_percentage, max_range_km " +
                "FROM drivers ORDER BY driver_id";

        synchronized (DriverRepository.class) {
            List<Driver> loaded = new ArrayList<>();
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql);
                 ResultSet rs = stmt != null ? stmt.executeQuery() : null) {
                if (rs == null) {
                    return;
                }

                while (rs.next()) {
                    int id = rs.getInt("driver_id");
                    String name = rs.getString("driver_name");
                    boolean available = rs.getBoolean("is_available");

                    double distance = rs.getDouble("distance");
                    if (rs.wasNull()) throw new SQLException("Driver distance must not be null");

                    double eta = rs.getDouble("eta_minutes");
                    if (rs.wasNull()) throw new SQLException("Driver ETA must not be null");

                    String type = rs.getString("driver_type");

                    double maxDistVal = rs.getDouble("max_delivery_distance_km");
                    Double maxDist = rs.wasNull() ? null : maxDistVal;

                    int maxItemsVal = rs.getInt("max_order_items");
                    Integer maxItems = rs.wasNull() ? null : maxItemsVal;

                    double batVal = rs.getDouble("battery_percentage");
                    Double bat = rs.wasNull() ? null : batVal;

                    double rngVal = rs.getDouble("max_range_km");
                    Double rng = rs.wasNull() ? null : rngVal;

                    loaded.add(mapRowToDriver(
                            id, name, available, distance, eta, type, maxDist, maxItems, bat, rng));
                }

                synchronized (driverList) {
                    driverList.clear();
                    driverList.addAll(loaded);
                }
            } catch (SQLException e) {
                throw new IllegalStateException(
                        "Failed to sync drivers from database: " + e.getMessage(), e);
            }
        }
    }

    public static Driver mapRowToDriver(int id, String name, boolean available, double distance,
                                        double eta, String type, Double maxDist, Integer maxItems,
                                        Double battery, Double range) {
        Driver d;
        if ("BICYCLE".equalsIgnoreCase(type)) {
            d = new BicycleDriver(
                    id, name, distance, eta, maxDist == null || maxDist <= 0 ? 5.0 : maxDist);
        } else if ("MOTORCYCLE".equalsIgnoreCase(type)) {
            d = new MotorcycleDriver(
                    id, name, distance, eta, maxDist == null || maxDist <= 0 ? 15.0 : maxDist);
        } else if ("CAR".equalsIgnoreCase(type)) {
            d = new CarDriver(
                    id, name, distance, eta, maxItems == null || maxItems <= 0 ? 20 : maxItems);
        } else if ("EV".equalsIgnoreCase(type) || "ELECTRIC".equalsIgnoreCase(type)) {
            double bat = (battery == null || !Double.isFinite(battery)
                    || battery < 0 || battery > 100) ? 0.0 : battery;
            double rng = (range == null || !Double.isFinite(range)
                    || range <= 0) ? 100.0 : range;
            d = new ElectricVehicleDriver(id, name, distance, eta, bat, rng);
        } else {
            d = new Driver(id, name, distance, eta);
        }

        d.setAvailable(available);
        return d;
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
        cacheDriverInMemory(driver);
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

    private static IllegalStateException idExhausted(Throwable cause) {
        return new IllegalStateException("Driver ID space exhausted.", cause);
    }

    private static int allocateDatabaseId(Connection conn) throws SQLException {
        for (int attempt = 0; attempt < 1024; attempt++) {
            long id;
            try (PreparedStatement next = conn.prepareStatement(
                    "SELECT nextval(pg_get_serial_sequence('drivers', 'driver_id'))");
                 ResultSet row = next.executeQuery()) {
                if (!row.next()) throw new SQLException("Driver sequence returned no value");
                id = row.getLong(1);
                if (row.wasNull()) throw new SQLException("Driver ID migration is required");
            }

            if (id <= 0 || id > Integer.MAX_VALUE) throw idExhausted(null);

            try (PreparedStatement exists = conn.prepareStatement(
                    "SELECT 1 FROM drivers WHERE driver_id = ?")) {
                exists.setInt(1, (int) id);
                try (ResultSet row = exists.executeQuery()) {
                    if (!row.next()) return (int) id;
                }
            }
        }

        throw new IllegalStateException(
                "Driver sequence overlaps existing IDs; maintenance is required.");
    }
    void cacheDriverInMemory(Driver driver) {
        if (driver == null) return;
        validateDriver(driver);
        synchronized (DriverRepository.class) {
            synchronized (driverList) {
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
        }
    }
    private int executeDriverInsert(Connection conn, Driver driver) throws SQLException {
        validateDriver(driver);

        String sql = "INSERT INTO drivers (driver_id, driver_name, is_available, distance, eta_minutes, " +
                "driver_type, max_delivery_distance_km, max_order_items, battery_percentage, max_range_km) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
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

            return stmt.executeUpdate();
        }
    }
    public Driver createDriver(DriverDraft draft) {
        if (draft == null) throw new IllegalArgumentException("Driver details are required.");
        Driver validated = draft.withId(1);
        validateDriver(validated);
        return persistNewDriver(validated, true);
    }

    public Driver insertDriver(Driver driver) {
        if (driver == null) throw new IllegalArgumentException("Driver details are required.");
        validateDriver(driver);
        return persistNewDriver(copyDriver(driver), false);
    }

    private Driver persistNewDriver(Driver driver, boolean generated) {
        synchronized (DriverRepository.class) {
            synchronized (driverList) {
                if (shouldUseDatabase()) {
                    try (Connection conn = DatabaseConnection.getConnection()) {
                        conn.setAutoCommit(false);
                        try {
                            try (PreparedStatement lock = conn.prepareStatement(
                                    "SELECT pg_advisory_xact_lock(731042, 2)")) {
                                lock.executeQuery().close();
                            }

                            if (generated) driver.setDriverID(allocateDatabaseId(conn));

                            if (executeDriverInsert(conn, driver) != 1) {
                                throw new SQLException("Driver creation did not insert exactly one row");
                            }

                            conn.commit();
                        } catch (SQLException | RuntimeException failure) {
                            try {
                                conn.rollback();
                            } catch (SQLException rollback) {
                                failure.addSuppressed(rollback);
                            }
                            throw failure;
                        }
                    } catch (SQLException failure) {
                        if ("2200H".equals(failure.getSQLState())) throw idExhausted(failure);
                        throw new IllegalStateException("Failed to create driver in database.", failure);
                    }
                } else {
                    if (generated) {
                        long maximum = driverList.stream()
                                .mapToLong(Driver::getDriverID)
                                .max()
                                .orElse(0);
                        if (maximum >= Integer.MAX_VALUE) throw idExhausted(null);
                        driver.setDriverID((int) (Math.max(0, maximum) + 1));
                    }

                    if (findById(driver.getDriverID()) != null) {
                        throw new IllegalArgumentException("Driver ID already exists.");
                    }
                }

                cacheDriverInMemory(driver);
                return copyDriver(driver);
            }
        }
    }
}
