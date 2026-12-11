package org.example.fooddelivery.domain;

import java.util.ArrayList;
import java.util.List;

public class Restaurant {
    private int id;
    private String name;
    private boolean isOpen;
    private String category;
    private List<MenuItem> menu;
    private Double latitude;
    private Double longitude;

    public Restaurant() {
        this.category = "Uncategorized";
        this.menu = new ArrayList<>();
    }

    public Restaurant(int id, String name, boolean isOpen) {
        this(id, name, isOpen, "Uncategorized", null, null);
    }

    public Restaurant(int id, String name, boolean isOpen, Double latitude, Double longitude) {
        this(id, name, isOpen, "Uncategorized", latitude, longitude);
    }
    public Restaurant(int id, String name, boolean isOpen, String category,
                      Double latitude, Double longitude) {
        this.id = id;
        this.name = name;
        this.isOpen = isOpen;
        this.category = (category == null || category.isBlank()) ? "Uncategorized" : category;
        this.menu = new ArrayList<>();
        setLatitude(latitude);
        setLongitude(longitude);
    }

    public int getId() {
        return id;
    }
    public void setId(int id) {this.id = id;}

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isOpen() {
        return isOpen;
    }

    public void setOpen(boolean open) {
        this.isOpen = open;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = (category == null || category.isBlank()) ? "Uncategorized" : category;
    }

    public List<MenuItem> getMenu() {
        return menu;
    }

    public void addMenuItem(MenuItem item) {
        if (item != null) {
            this.menu.add(item);
        }
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        if (latitude != null && (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0)) {
            throw new IllegalArgumentException("Invalid restaurant latitude: must be between -90 and 90.");
        }
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        if (longitude != null && (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0)) {
            throw new IllegalArgumentException("Invalid restaurant longitude: must be between -180 and 180.");
        }
        this.longitude = longitude;
    }
    public boolean hasUsableCoordinates() {
        return getLatitude() != null
                && getLongitude() != null
                && Double.isFinite(getLatitude())
                && Double.isFinite(getLongitude())
                && getLatitude() >= -90.0
                && getLatitude() <= 90.0
                && getLongitude() >= -180.0
                && getLongitude() <= 180.0;
    }
    public Restaurant copy() {
        Restaurant copy = new Restaurant(this.id, this.name, this.isOpen,
                this.category, this.latitude, this.longitude);
        if (this.menu != null) {
            for (MenuItem m : this.menu) {
                if (m != null) {
                    copy.addMenuItem(new MenuItem(m.getId(), m.getName(), m.getPrice(), m.isAvailable()));
                }
            }
        }
        return copy;
    }
}
