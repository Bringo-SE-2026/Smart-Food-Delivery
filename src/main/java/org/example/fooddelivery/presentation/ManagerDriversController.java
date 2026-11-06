package org.example.fooddelivery.presentation;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import org.example.fooddelivery.domain.BicycleDriver;
import org.example.fooddelivery.domain.CarDriver;
import org.example.fooddelivery.domain.Driver;
import org.example.fooddelivery.domain.DriverDraft;
import org.example.fooddelivery.domain.ElectricVehicleDriver;
import org.example.fooddelivery.domain.MotorcycleDriver;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class ManagerDriversController extends ManagerPageController {
    @FXML
    private Label totalDriversValue,
            availableDriversValue,
            busyDriversValue,
            ruleSummaryLabel,
            feedbackLabel;
    @FXML
    private TextField searchDriverField,
            driverIdField,
            driverNameField,
            driverDistanceField,
            driverEtaField,
            maxDistanceField,
            maxItemsField,
            batteryField,
            maxRangeField;
    @FXML private ComboBox<String> typeFilterCombo, driverTypeCombo;
    @FXML private CheckBox driverAvailableCheck;
    @FXML private VBox maxDistanceBox, maxItemsBox;
    @FXML private HBox electricBox;
    @FXML private ListView<Driver> driversList;
    @FXML private Button newDriverButton, saveDriverButton;

    private List<Driver> fleet = List.of();
    private boolean loading;
    private Integer preferredDriverId;
    private Integer editingDriverId;
    private record DriverSaveResult(int id, List<Driver> fleet) { }

    @FXML
    private void initialize() {
        driverIdField.setEditable(false);
        typeFilterCombo.setItems(
                FXCollections.observableArrayList(
                        "All Types",
                        "BICYCLE",
                        "MOTORCYCLE",
                        "CAR",
                        "ELECTRIC",
                        "STANDARD"));
        typeFilterCombo.setValue("All Types");
        typeFilterCombo.valueProperty().addListener((o, a, b) -> applyFilters());
        searchDriverField.textProperty().addListener((o, a, b) -> applyFilters());

        driverTypeCombo.setItems(
                FXCollections.observableArrayList(
                        "BICYCLE", "MOTORCYCLE", "CAR", "ELECTRIC", "STANDARD"));
        driverTypeCombo.setValue("BICYCLE");
        driverTypeCombo.valueProperty().addListener((o, a, b) -> updateTypeFieldsVisibility(b));
        updateTypeFieldsVisibility("BICYCLE");

        driversList.setPlaceholder(new Label("No drivers match the current filter"));
        driversList.setCellFactory(
                list ->
                        new ListCell<>() {
                            @Override
                            protected void updateItem(Driver d, boolean empty) {
                                super.updateItem(d, empty);
                                setText(null);
                                if (empty || d == null) {
                                    setGraphic(null);
                                    return;
                                }
                                Label idLabel =
                                        new Label("#" + d.getDriverID() + " · " + driverTypeName(d));
                                idLabel.getStyleClass().add("order-number");
                                Label badge = new Label(d.isAvailable() ? "Available" : "Busy");
                                badge.getStyleClass().add("status-badge");
                                badge.getStyleClass()
                                        .add(
                                                d.isAvailable()
                                                        ? "status-delivered"
                                                        : "status-cancelled");
                                Region gap = new Region();
                                HBox.setHgrow(gap, Priority.ALWAYS);
                                HBox top = new HBox(8, idLabel, gap, badge);
                                top.setAlignment(Pos.CENTER_LEFT);

                                Label name = new Label(d.getDriverName());
                                name.getStyleClass().add("order-card-restaurant");

                                Label meta =
                                        new Label(
                                                String.format(
                                                        Locale.US,
                                                        "%.1f km away · ETA %.0f min · %s",
                                                        d.getDistance(),
                                                        d.getEtaMinutes(),
                                                        driverConstraintSummary(d)));
                                meta.getStyleClass().add("order-card-meta");
                                meta.setWrapText(true);

                                VBox card = new VBox(8, top, name, meta);
                                card.getStyleClass().add("order-card");
                                card.prefWidthProperty().bind(widthProperty().subtract(12));
                                setGraphic(card);
                            }
                        });

        driversList
                .getSelectionModel()
                .selectedItemProperty()
                .addListener((o, a, b) -> onDriverSelected(b));
    }

    @Override
    protected void onSessionReady() {
        handleRefresh();
    }

    private void updateTypeFieldsVisibility(String type) {
        String t = type == null ? "STANDARD" : type;
        boolean isDistance = t.equals("BICYCLE") || t.equals("MOTORCYCLE");
        boolean isCar = t.equals("CAR");
        boolean isEv = t.equals("ELECTRIC");

        maxDistanceBox.setVisible(isDistance);
        maxDistanceBox.setManaged(isDistance);

        maxItemsBox.setVisible(isCar);
        maxItemsBox.setManaged(isCar);

        electricBox.setVisible(isEv);
        electricBox.setManaged(isEv);

        ruleSummaryLabel.setText(
                switch (t) {
                    case "BICYCLE" ->
                            "Bicycles deliver orders within their maximum delivery distance (km).";
                    case "MOTORCYCLE" ->
                            "Motorcycles support medium-distance deliveries up to max distance (km).";
                    case "CAR" ->
                            "Cars support larger orders up to their maximum item count capacity.";
                    case "ELECTRIC" ->
                            "Electric vehicles require remaining range (maxRange × battery%) >= order distance.";
                    default -> "Standard drivers can deliver any valid positive distance.";
                });
    }

    static String driverTypeName(Driver d) {
        if (d instanceof BicycleDriver) return "BICYCLE";
        if (d instanceof MotorcycleDriver) return "MOTORCYCLE";
        if (d instanceof CarDriver) return "CAR";
        if (d instanceof ElectricVehicleDriver) return "ELECTRIC";
        return "STANDARD";
    }

    static String driverConstraintSummary(Driver d) {
        if (d instanceof BicycleDriver b) {
            return String.format(Locale.US, "Max %.1f km", b.getMaxDeliveryDistanceKm());
        }
        if (d instanceof MotorcycleDriver m) {
            return String.format(Locale.US, "Max %.1f km", m.getMaxDeliveryDistanceKm());
        }
        if (d instanceof CarDriver c) {
            return "Max " + c.getMaxOrderItems() + " items";
        }
        if (d instanceof ElectricVehicleDriver ev) {
            double rem = ev.getMaxRangeKm() * (ev.getBatteryPercentage() / 100.0);
            return String.format(
                    Locale.US, "Battery %.0f%% (%.1f km range)", ev.getBatteryPercentage(), rem);
        }
        return "Standard range";
    }

    @FXML
    public void handleRefresh() {
        if (loading || isMutating()) return;
        Driver selected = driversList.getSelectionModel().getSelectedItem();
        if (selected != null && preferredDriverId == null) {
            preferredDriverId = selected.getDriverID();
        }
        loading = true;
        feedbackLabel.setText("");
        read(
                () -> session.services().listAllDrivers(session.user()),
                result -> {
                    loading = false;
                    fleet = List.copyOf(result);
                    updateStats();
                    applyFilters();
                    feedbackLabel.setText("");
                },
                error -> {
                    loading = false;
                    feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.LOAD));
                });
    }

    private void updateStats() {
        long avail = fleet.stream().filter(Driver::isAvailable).count();
        long busy = fleet.size() - avail;
        totalDriversValue.setText(Integer.toString(fleet.size()));
        availableDriversValue.setText(Long.toString(avail));
        busyDriversValue.setText(Long.toString(busy));

    }

    private void applyFilters() {
        String typeFilter = typeFilterCombo.getValue();
        String query =
                searchDriverField.getText() == null
                        ? ""
                        : searchDriverField.getText().trim().toLowerCase(Locale.ROOT);

        List<Driver> visible =
                fleet.stream()
                        .filter(
                                d ->
                                        typeFilter == null
                                                || typeFilter.equals("All Types")
                                                || driverTypeName(d).equalsIgnoreCase(typeFilter))
                        .filter(
                                d ->
                                        query.isEmpty()
                                                || ("#" + d.getDriverID()).contains(query)
                                                || (d.getDriverName() != null
                                                        && d.getDriverName()
                                                                .toLowerCase(Locale.ROOT)
                                                                .contains(query)))
                        .sorted(Comparator.comparingInt(Driver::getDriverID))
                        .toList();

        Integer id = preferredDriverId;
        if (id == null && driversList.getSelectionModel().getSelectedItem() != null) {
            id = driversList.getSelectionModel().getSelectedItem().getDriverID();
        }
        driversList.getItems().setAll(visible);
        Driver match = null;
        for (Driver d : visible) {
            if (Objects.equals(id, d.getDriverID())) {
                match = d;
                break;
            }
        }
        if (match != null) {
            driversList.getSelectionModel().select(match);
        } else if (!visible.isEmpty()) {
            driversList.getSelectionModel().selectFirst();
        } else {
            handleNewDriver();
        }
        if (!loading) preferredDriverId = null;
    }

    private void onDriverSelected(Driver d) {
        if (d == null) return;
        editingDriverId = d.getDriverID();
        saveDriverButton.setText("Save Driver");
        driverIdField.setText(Integer.toString(d.getDriverID()));
        driverNameField.setText(d.getDriverName());
        String type = driverTypeName(d);
        driverTypeCombo.setValue(type);
        updateTypeFieldsVisibility(type);
        driverAvailableCheck.setSelected(d.isAvailable());
        // Editable doubles must round-trip through parseDouble without display rounding.
        driverDistanceField.setText(Double.toString(d.getDistance()));
        driverEtaField.setText(Double.toString(d.getEtaMinutes()));

        if (d instanceof BicycleDriver b) {
            maxDistanceField.setText(
                    Double.toString(b.getMaxDeliveryDistanceKm()));
        } else if (d instanceof MotorcycleDriver m) {
            maxDistanceField.setText(
                    Double.toString(m.getMaxDeliveryDistanceKm()));
        } else if (d instanceof CarDriver c) {
            maxItemsField.setText(Integer.toString(c.getMaxOrderItems()));
        } else if (d instanceof ElectricVehicleDriver ev) {
            batteryField.setText(Double.toString(ev.getBatteryPercentage()));
            maxRangeField.setText(Double.toString(ev.getMaxRangeKm()));
        }
    }

    @FXML
    public void handleNewDriver() {
        editingDriverId = null;
        driverIdField.setText("Assigned on save");
        saveDriverButton.setText("Create Driver");
        driverNameField.setText("");
        driverTypeCombo.setValue("BICYCLE");
        driverAvailableCheck.setSelected(true);
        driverDistanceField.setText("3.0");
        driverEtaField.setText("8.0");
        maxDistanceField.setText("5.0");
        maxItemsField.setText("20");
        batteryField.setText("85");
        maxRangeField.setText("100.0");
    }

    @FXML
    public void handleSaveDriver() {
        if (isMutating()) return;
        try {
            Integer id = editingDriverId;
            boolean creating = id == null;
            String name =
                    driverNameField.getText() == null ? "" : driverNameField.getText().trim();
            double distance = Double.parseDouble(driverDistanceField.getText().trim());
            double eta = Double.parseDouble(driverEtaField.getText().trim());
            String type =
                    driverTypeCombo.getValue() == null ? "STANDARD" : driverTypeCombo.getValue();

            DriverDraft draft = new DriverDraft(type, name, driverAvailableCheck.isSelected(), distance, eta,
                    type.equals("BICYCLE") || type.equals("MOTORCYCLE")
                            ? Double.parseDouble(maxDistanceField.getText().trim()) : 0,
                    type.equals("CAR") ? Integer.parseInt(maxItemsField.getText().trim()) : 0,
                    type.equals("ELECTRIC") ? Double.parseDouble(batteryField.getText().trim()) : 0,
                    type.equals("ELECTRIC") ? Double.parseDouble(maxRangeField.getText().trim()) : 0);

            mutate(
                    saveDriverButton,
                    () -> {
                        Driver saved = creating
                                ? session.services().createDriver(session.user(), draft)
                                : session.services().saveDriver(session.user(), draft.withId(id));
                        return new DriverSaveResult(saved.getDriverID(),
                                session.services().driverRepository().getAllDrivers());
                    },
                    saved -> {
                        fleet = List.copyOf(saved.fleet());
                        preferredDriverId = saved.id();
                        updateStats();
                        applyFilters();
                        feedbackLabel.setText(
                                "Saved "
                                        + type
                                        + " driver '"
                                        + name
                                        + "' (#"
                                        + saved.id()
                                        + ").");
                    },
                    error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
        } catch (NumberFormatException e) {
            feedbackLabel.setText("Enter valid numeric values for distance, ETA, and limits.");
        } catch (IllegalArgumentException e) {
            feedbackLabel.setText(errorMessage(e, UserErrorMessages.Operation.SAVE));
        }
    }
}
