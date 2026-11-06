package org.example.fooddelivery.presentation;

import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.Modality;
import java.io.IOException;
import org.example.fooddelivery.service.CustomerServices;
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

import org.example.fooddelivery.domain.MenuItem;
import org.example.fooddelivery.domain.Restaurant;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class ManagerRestaurantsController extends ManagerPageController {
    @FXML
    private Label totalRestaurantsValue,
            openRestaurantsValue,
            availableItemsValue,
            selectedRestaurantTitle,
            selectedRestaurantCategory,
            selectedRestaurantBadge,
            feedbackLabel;
    @FXML private TextField searchField, restaurantIdField, restaurantNameField;
    @FXML private TextField restaurantLatitudeField, restaurantLongitudeField;
    @FXML private TextField menuItemIdField, menuItemNameField, menuItemPriceField;
    @FXML private ComboBox<String> openFilter, restaurantCategoryCombo;
    @FXML private CheckBox restaurantOpenCheck, menuItemAvailableCheck;
    @FXML private ListView<Restaurant> restaurantsList;
    @FXML private ListView<MenuItem> menuItemsList;
    @FXML
    private Button saveRestaurantButton,
            toggleOpenButton,
            newRestaurantButton,
            saveMenuItemButton,
            newMenuItemButton;

    private List<Restaurant> catalog = List.of();
    private boolean loading, creatingRestaurant, changingSelection;
    private long refreshVersion;
    private Integer editingRestaurantId, editingMenuItemId, menuFormRestaurantId;
    private Integer preferredRestaurantId;
    private record RestaurantSaveResult(int id, List<Restaurant> catalog) { }

    @FXML
    private void initialize() {
        restaurantIdField.setEditable(false);
        menuItemIdField.setEditable(false);
        openFilter.setItems(FXCollections.observableArrayList("All", "Open", "Closed"));
        openFilter.setValue("All");
        openFilter.valueProperty().addListener((o, a, b) -> applyFilters());
        searchField.textProperty().addListener((o, a, b) -> applyFilters());

        restaurantCategoryCombo.setItems(
                FXCollections.observableArrayList(
                        "Fast Food",
                        "Pizza",
                        "Chicken",
                        "Desserts",
                        "Drinks",
                        "Asian",
                        "Healthy"));
        restaurantCategoryCombo.setValue("Fast Food");

        restaurantsList.setPlaceholder(new Label("No restaurants found"));
        restaurantsList.setCellFactory(
                list ->
                        new ListCell<>() {
                            @Override
                            protected void updateItem(Restaurant r, boolean empty) {
                                super.updateItem(r, empty);
                                setText(null);
                                if (empty || r == null) {
                                    setGraphic(null);
                                    return;
                                }
                                Label idLabel = new Label("#" + r.getId());
                                idLabel.getStyleClass().add("order-number");
                                Label badge = new Label(r.isOpen() ? "Open" : "Closed");
                                badge.getStyleClass().add("status-badge");
                                badge.getStyleClass()
                                        .add(r.isOpen() ? "status-delivered" : "status-cancelled");
                                Region gap = new Region();
                                HBox.setHgrow(gap, Priority.ALWAYS);
                                HBox top = new HBox(8, idLabel, gap, badge);
                                top.setAlignment(Pos.CENTER_LEFT);

                                Label name = new Label(r.getName());
                                name.getStyleClass().add("order-card-restaurant");
                                name.setWrapText(true);

                                long avail =
                                        r.getMenu().stream().filter(MenuItem::isAvailable).count();
                                Label meta =
                                        new Label(
                                                (r.getCategory() == null
                                                                ? "Uncategorized"
                                                                : r.getCategory())
                                                        + " · "
                                                        + avail
                                                        + "/"
                                                        + r.getMenu().size()
                                                        + " dishes available");
                                meta.getStyleClass().add("order-card-meta");

                                VBox card = new VBox(8, top, name, meta);
                                card.getStyleClass().add("order-card");
                                card.prefWidthProperty().bind(widthProperty().subtract(12));
                                setGraphic(card);
                            }
                        });

        menuItemsList.setPlaceholder(new Label("No menu items for this restaurant"));
        menuItemsList.setCellFactory(
                list ->
                        new ListCell<>() {
                            @Override
                            protected void updateItem(MenuItem m, boolean empty) {
                                super.updateItem(m, empty);
                                setText(null);
                                if (empty || m == null) {
                                    setGraphic(null);
                                    return;
                                }
                                Label idLabel = new Label("Item #" + m.getId());
                                idLabel.getStyleClass().add("order-number");
                                Label badge =
                                        new Label(m.isAvailable() ? "Available" : "Unavailable");
                                badge.getStyleClass().add("status-badge");
                                badge.getStyleClass()
                                        .add(
                                                m.isAvailable()
                                                        ? "status-delivered"
                                                        : "status-cancelled");
                                Region gap = new Region();
                                HBox.setHgrow(gap, Priority.ALWAYS);
                                HBox top = new HBox(8, idLabel, gap, badge);
                                top.setAlignment(Pos.CENTER_LEFT);

                                Label name = new Label(m.getName());
                                name.getStyleClass().add("order-card-restaurant");
                                Label price = new Label(money(m.getPrice()));
                                price.getStyleClass().add("order-card-price");
                                Region spacer = new Region();
                                HBox.setHgrow(spacer, Priority.ALWAYS);
                                HBox bottom = new HBox(8, name, spacer, price);
                                bottom.setAlignment(Pos.CENTER_LEFT);

                                VBox card = new VBox(8, top, bottom);
                                card.getStyleClass().add("order-card");
                                card.prefWidthProperty().bind(widthProperty().subtract(12));
                                setGraphic(card);
                            }
                        });

        restaurantsList
                .getSelectionModel()
                .selectedItemProperty()
                .addListener((o, a, b) -> {
                    if (!changingSelection) onRestaurantSelected(b);
                });
        menuItemsList
                .getSelectionModel()
                .selectedItemProperty()
                .addListener((o, a, b) -> onMenuItemSelected(b));
        onRestaurantSelected(null);
    }

    @Override
    protected void onSessionReady() {
        onRestaurantSelected(null);
        handleRefresh();
    }

    @FXML
    public void handleRefresh() {
        if (loading || isMutating()) return;
        Restaurant selected = restaurantsList.getSelectionModel().getSelectedItem();
        if (selected != null && preferredRestaurantId == null) {
            preferredRestaurantId = selected.getId();
        }
        loading = true;
        long requestVersion = ++refreshVersion;
        feedbackLabel.setText("");
        read(
                () -> session.services().listAllRestaurants(session.user()),
                result -> {
                    if (requestVersion != refreshVersion) return;
                    loading = false;
                    catalog = List.copyOf(result);
                    updateStats();
                    applyFilters();
                    if (!creatingRestaurant) feedbackLabel.setText("");
                },
                error -> {
                    if (requestVersion != refreshVersion) return;
                    loading = false;
                    feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.LOAD));
                });
    }

    private void updateStats() {
        totalRestaurantsValue.setText(Integer.toString(catalog.size()));
        openRestaurantsValue.setText(
                Long.toString(catalog.stream().filter(Restaurant::isOpen).count()));
        long availDishes =
                catalog.stream()
                        .flatMap(r -> r.getMenu().stream())
                        .filter(MenuItem::isAvailable)
                        .count();
        availableItemsValue.setText(Long.toString(availDishes));
    }

    private void applyFilters() {
        if (changingSelection) return;
        String filter = openFilter.getValue();
        String query =
                searchField.getText() == null
                        ? ""
                        : searchField.getText().trim().toLowerCase(Locale.ROOT);
        List<Restaurant> visible =
                catalog.stream()
                        .filter(
                                r ->
                                        filter == null
                                                || filter.equals("All")
                                                || (filter.equals("Open") && r.isOpen())
                                                || (filter.equals("Closed") && !r.isOpen()))
                        .filter(
                                r ->
                                        query.isEmpty()
                                                || (r.getName() != null
                                                        && r.getName()
                                                                .toLowerCase(Locale.ROOT)
                                                                .contains(query))
                                                || (r.getCategory() != null
                                                        && r.getCategory()
                                                                .toLowerCase(Locale.ROOT)
                                                                .contains(query)))
                        .sorted(Comparator.comparingInt(Restaurant::getId))
                        .toList();

        Integer id = preferredRestaurantId;
        if (id == null && restaurantsList.getSelectionModel().getSelectedItem() != null) {
            id = restaurantsList.getSelectionModel().getSelectedItem().getId();
        }
        changingSelection = true;
        try {
            restaurantsList.getItems().setAll(visible);
            restaurantsList.getSelectionModel().clearSelection();
            if (!creatingRestaurant) {
                Restaurant match = null;
                for (Restaurant r : visible) {
                    if (Objects.equals(id, r.getId())) { match = r; break; }
                }
                if (match != null) restaurantsList.getSelectionModel().select(match);
                else if (!visible.isEmpty()) restaurantsList.getSelectionModel().selectFirst();
            }
        } finally {
            changingSelection = false;
        }
        onRestaurantSelected(restaurantsList.getSelectionModel().getSelectedItem());
        if (!loading) preferredRestaurantId = null;
    }

    private void onRestaurantSelected(Restaurant r) {
        if (r == null) {
            editingRestaurantId = null;
            selectedRestaurantTitle.setText("No restaurant selected");
            selectedRestaurantCategory.setText("Choose or create a restaurant on the left");
            selectedRestaurantBadge.setText("—");
            menuItemsList.getSelectionModel().clearSelection();
            menuItemsList.getItems().clear();
            clearMenuForm();
            setMenuEnabled(false);
            toggleOpenButton.setDisable(true);
            return;
        }
        creatingRestaurant = false;
        preferredRestaurantId = null;
        selectedRestaurantTitle.setText(r.getName() + " (#" + r.getId() + ")");
        selectedRestaurantCategory.setText(
                "Category: " + (r.getCategory() == null ? "Uncategorized" : r.getCategory()));
        selectedRestaurantBadge.setText(r.isOpen() ? "Open" : "Closed");
        selectedRestaurantBadge
                .getStyleClass()
                .removeAll("status-delivered", "status-cancelled", "status-progress");
        selectedRestaurantBadge
                .getStyleClass()
                .add(r.isOpen() ? "status-delivered" : "status-cancelled");

        editingRestaurantId = r.getId();
        restaurantIdField.setText(Integer.toString(r.getId()));
        restaurantNameField.setText(r.getName());
        restaurantCategoryCombo.setValue(
                r.getCategory() == null ? "Fast Food" : r.getCategory());
        restaurantOpenCheck.setSelected(r.isOpen());
        if (restaurantLatitudeField != null) {
            restaurantLatitudeField.setText(
                    r.getLatitude() == null
                            ? ""
                            : String.format(Locale.US, "%.8f", r.getLatitude()));
        }
        if (restaurantLongitudeField != null) {
            restaurantLongitudeField.setText(
                    r.getLongitude() == null
                            ? ""
                            : String.format(Locale.US, "%.8f", r.getLongitude()));
        }
        toggleOpenButton.setDisable(false);
        setMenuEnabled(true);

        menuItemsList.getSelectionModel().clearSelection();
        clearMenuForm();
        menuItemsList.getItems().setAll(r.getMenu());
        if (!r.getMenu().isEmpty()) {
            menuItemsList.getSelectionModel().selectFirst();
        } else {
            handleNewMenuItem();
        }
    }

    private void onMenuItemSelected(MenuItem m) {
        Restaurant target = currentMenuRestaurant();
        if (m == null || target == null
                || target.getMenu().stream().noneMatch(item -> item.getId() == m.getId())) {
            clearMenuForm();
            return;
        }
        menuFormRestaurantId = target.getId();
        editingMenuItemId = m.getId();
        menuItemIdField.setText(Integer.toString(m.getId()));
        menuItemNameField.setText(m.getName());
        menuItemPriceField.setText(String.format(Locale.US, "%.2f", m.getPrice()));
        menuItemAvailableCheck.setSelected(m.isAvailable());
    }

    private void clearMenuForm() {
        editingMenuItemId = null;
        menuFormRestaurantId = null;
        menuItemIdField.clear();
        menuItemNameField.clear();
        menuItemPriceField.clear();
        menuItemAvailableCheck.setSelected(false);
    }

    private void setMenuEnabled(boolean enabled) {
        newMenuItemButton.setDisable(!enabled);
        saveMenuItemButton.setDisable(!enabled);
        menuItemsList.setDisable(!enabled);
        menuItemIdField.setDisable(!enabled);
        menuItemNameField.setDisable(!enabled);
        menuItemPriceField.setDisable(!enabled);
        menuItemAvailableCheck.setDisable(!enabled);
    }

    /** Resolve only an explicitly selected, committed restaurant, never the unsaved form. */
    private Restaurant currentMenuRestaurant() {
        Restaurant selected = restaurantsList.getSelectionModel().getSelectedItem();
        if (creatingRestaurant || editingRestaurantId == null || selected == null || session == null
                || selected.getId() <= 0 || selected.getId() != editingRestaurantId) return null;
        return session.services().restaurantRepository().findById(selected.getId());
    }

    @FXML
    public void handleNewRestaurant() {
        if (isMutating()) return;
        creatingRestaurant = true;
        refreshVersion++;
        loading = false;
        preferredRestaurantId = null;
        editingRestaurantId = null;
        restaurantsList.getSelectionModel().clearSelection();
        onRestaurantSelected(null);
        restaurantIdField.setText("Assigned on save");
        restaurantNameField.setText("");
        restaurantCategoryCombo.setValue("Fast Food");
        restaurantOpenCheck.setSelected(true);
        if (restaurantLatitudeField != null) restaurantLatitudeField.clear();
        if (restaurantLongitudeField != null) restaurantLongitudeField.clear();
        restaurantNameField.requestFocus();
    }

    @FXML
    public void handleRestaurantLocation() {
        if (isMutating()) return;
        try {
            FXMLLoader loader = new FXMLLoader(CustomerNavigation.resource("MapDialog.fxml"));
            Parent root = loader.load();
            MapDialogController controller = loader.getController();
            Double lat = coordinateOrNull(restaurantLatitudeField.getText());
            Double lng = coordinateOrNull(restaurantLongitudeField.getText());
            controller.configureRestaurantLocation(lat, lng);
            Stage dialog = new Stage();
            dialog.setTitle("Select Restaurant Location");
            dialog.initOwner(restaurantNameField.getScene().getWindow());
            dialog.initModality(Modality.WINDOW_MODAL);
            dialog.setMinWidth(520);
            dialog.setMinHeight(420);
            dialog.setResizable(true);
            dialog.setScene(new Scene(root, 650, 520));
            controller.setDialogStage(dialog);
            dialog.showAndWait();
            if (!controller.isConfirmed()) return;
            restaurantLatitudeField.setText(Double.toString(controller.getLatitude()));
            restaurantLongitudeField.setText(Double.toString(controller.getLongitude()));
            feedbackLabel.setText("Location selected. Save the restaurant to apply it.");
        } catch (IOException ex) {
            feedbackLabel.setText("Could not open the map. Enter valid coordinates in the fields below.");
        }
    }

    private static Double coordinateOrNull(String text) {
        try {
            return text == null || text.isBlank() ? null : Double.valueOf(text.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    @FXML
    public void handleSaveRestaurant() {
        if (isMutating()) return;
        boolean creating = creatingRestaurant || editingRestaurantId == null;
        int id = creating ? 0 : editingRestaurantId;
        String name =
                restaurantNameField.getText() == null ? "" : restaurantNameField.getText().trim();
        if (name.isBlank()) {
            feedbackLabel.setText(errorMessage(new IllegalArgumentException(
                    "Restaurant name must not be blank."), UserErrorMessages.Operation.SAVE));
            return;
        }
        String category =
                restaurantCategoryCombo.getEditor().getText() != null
                                && !restaurantCategoryCombo.getEditor().getText().isBlank()
                        ? restaurantCategoryCombo.getEditor().getText().trim()
                        : restaurantCategoryCombo.getValue();
        boolean isOpen = restaurantOpenCheck.isSelected();
        Double latitude = null;
        Double longitude = null;
        try {
            if (restaurantLatitudeField != null
                    && restaurantLatitudeField.getText() != null
                    && !restaurantLatitudeField.getText().isBlank()) {
                latitude = Double.parseDouble(restaurantLatitudeField.getText().trim());
            }
            if (restaurantLongitudeField != null
                    && restaurantLongitudeField.getText() != null
                    && !restaurantLongitudeField.getText().isBlank()) {
                longitude = Double.parseDouble(restaurantLongitudeField.getText().trim());
            }
        } catch (NumberFormatException e) {
            feedbackLabel.setText("Enter valid decimal numbers for latitude and longitude.");
            return;
        }
        Restaurant draft;
        try {
            draft =
                    new Restaurant(
                            id,
                            name,
                            isOpen,
                            category == null || category.isBlank() ? "Uncategorized" : category,
                            latitude,
                            longitude);
            if (!CustomerServices.hasUsableRestaurantCoordinates(draft)) {
                feedbackLabel.setText("Select the restaurant location on the map or enter both coordinates before saving.");
                return;
            }
        } catch (IllegalArgumentException e) {
            feedbackLabel.setText(errorMessage(e, UserErrorMessages.Operation.SAVE));
            return;
        }

        if (creating) {
            creatingRestaurant = true;
            restaurantsList.getSelectionModel().clearSelection();
            onRestaurantSelected(null);
            // A refresh started before this write must not replace its committed selection.
            refreshVersion++;
            loading = false;
        }
        mutate(
                saveRestaurantButton,
                () -> {
                    Restaurant saved = creating
                            ? session.services().createRestaurant(session.user(), draft)
                            : session.services().saveRestaurant(session.user(), draft);
                    return new RestaurantSaveResult(saved.getId(),
                            session.services().restaurantRepository().snapshotRestaurants());
                },
                saved -> {
                    catalog = saved.catalog();
                    creatingRestaurant = false;
                    preferredRestaurantId = saved.id();
                    if (creating) {
                        changingSelection = true;
                        try {
                            openFilter.setValue("All");
                            searchField.clear();
                        } finally {
                            changingSelection = false;
                        }
                    }
                    updateStats();
                    applyFilters();
                    feedbackLabel.setText("Saved restaurant '" + name + "' (#" + saved.id() + ").");
                },
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }

    @FXML
    public void handleToggleRestaurantOpen() {
        Restaurant selected = currentMenuRestaurant();
        if (selected == null || isMutating()) return;
        int id = selected.getId();
        mutate(
                toggleOpenButton,
                () -> {
                    session.services().toggleRestaurantOpen(session.user(), selected);
                    return session.services().restaurantRepository().snapshotRestaurants();
                },
                updatedList -> {
                    catalog = List.copyOf(updatedList);
                    preferredRestaurantId = id;
                    updateStats();
                    applyFilters();
                    feedbackLabel.setText(
                            "Updated open/closed status for '" + selected.getName() + "'.");
                },
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }

    @FXML
    public void handleNewMenuItem() {
        if (isMutating()) return;
        Restaurant target = currentMenuRestaurant();
        if (target == null) {
            feedbackLabel.setText(errorMessage(new IllegalArgumentException(
                    "Select a restaurant first."), UserErrorMessages.Operation.SAVE));
            return;
        }
        menuItemsList.getSelectionModel().clearSelection();
        menuFormRestaurantId = target.getId();
        editingMenuItemId = null;
        menuItemIdField.setText("Assigned on save");
        menuItemNameField.setText("");
        menuItemPriceField.setText("15.00");
        menuItemAvailableCheck.setSelected(true);
    }

    @FXML
    public void handleSaveMenuItem() {
        if (isMutating()) return;
        Restaurant selected = currentMenuRestaurant();
        if (selected == null || !Objects.equals(menuFormRestaurantId, selected.getId())) {
            feedbackLabel.setText(errorMessage(new IllegalArgumentException(
                    "Select a restaurant first."), UserErrorMessages.Operation.SAVE));
            return;
        }
        boolean creating = editingMenuItemId == null;
        int itemId = creating ? 0 : editingMenuItemId;
        if (!creating && selected.getMenu().stream().noneMatch(item -> item.getId() == itemId)) {
            feedbackLabel.setText(errorMessage(new IllegalArgumentException(
                    "Menu item not found in this restaurant."), UserErrorMessages.Operation.SAVE));
            return;
        }
        double price;
        try {
            price = Double.parseDouble(menuItemPriceField.getText().trim());
        } catch (NumberFormatException e) {
            feedbackLabel.setText("Enter a valid numeric price.");
            return;
        }
        String name =
                menuItemNameField.getText() == null ? "" : menuItemNameField.getText().trim();
        boolean available = menuItemAvailableCheck.isSelected();
        MenuItem item = new MenuItem(itemId, name, price, available);
        int restId = selected.getId();

        mutate(
                saveMenuItemButton,
                () -> {
                    if (creating) session.services().createMenuItem(session.user(), restId, item);
                    else session.services().saveMenuItem(session.user(), restId, item);
                    return session.services().restaurantRepository().snapshotRestaurants();
                },
                updatedList -> {
                    catalog = List.copyOf(updatedList);
                    preferredRestaurantId = restId;
                    updateStats();
                    applyFilters();
                    feedbackLabel.setText(
                            "Saved dish '"
                                    + name
                                    + "' ("
                                    + money(price)
                                    + ") to "
                                    + selected.getName()
                                    + ".");
                },
                error -> feedbackLabel.setText(errorMessage(error, UserErrorMessages.Operation.SAVE)));
    }
}
