package org.example.fooddelivery.presentation;

import javafx.scene.Group;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.transform.Scale;

public final class UiIcon extends StackPane {
    private String name = "grid";
    private double size = 20;

    public UiIcon() {
        setMouseTransparent(true);
        getStyleClass().add("ui-icon");
        redraw();
    }

    public UiIcon(String name, double size) {
        this();
        this.name = name;
        this.size = size;
        redraw();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
        redraw();
    }

    public double getSize() {
        return size;
    }

    public void setSize(double size) {
        this.size = size;
        redraw();
    }

    private void redraw() {
        String path =
                switch (name) {
                    case "bell" -> "M5 17 H19 L17 14 V9 A5 5 0 0 0 7 9 V14 Z M10 20 Q12 23 14 20 M12 2 V4";
                    case "home" -> "M3 10 L12 3 L21 10 M5 9 V21 H10 V15 H14 V21 H19 V9";
                    case "restaurant" ->
                            "M4 3 V8 Q7 11 10 8 V3 M7 3 V21 M18 3 Q13 7 15 13 H19 M19 3 V21";
                    case "orders" -> "M8 5 H5 V22 H19 V5 H16 M9 3 H15 V7 H9 Z M8 12 H16 M8 17 H14";
                    case "cart" ->
                            "M2 3 H5 L8 16 H19 L22 7 H6 M9 20 A1 1 0 1 0 9.1 20 M18 20 A1 1 0 1 0"
                                    + " 18.1 20";
                    case "user" -> "M12 3 A4 4 0 1 0 12.1 3 M4 22 V19 Q4 13 12 13 Q20 13 20 19 V22";
                    case "logout" -> "M10 3 H3 V21 H10 M9 12 H22 M17 7 L22 12 L17 17";
                    case "pin" ->
                            "M12 22 C10 18 4 14 4 9 A8 8 0 1 1 20 9 C20 14 14 18 12 22 Z M12 6 A3 3"
                                    + " 0 1 0 12.1 6";
                    case "burger" ->
                            "M3 9 C3 1 21 1 21 9 Z M2 12 H22 M3 15 H21 M4 18 Q4 21 7 21 H17 Q20 21"
                                    + " 20 18 Z M8 6 H8.1 M12 5 H12.1 M16 6 H16.1";
                    case "pizza" ->
                            "M5 3 Q14 1 22 10 L3 22 Z M5 7 Q14 5 19 12 M8 11 A1.5 1.5 0 1 0 8.1 11"
                                    + " M12 14 A1.5 1.5 0 1 0 12.1 14";
                    case "chicken" ->
                            "M10 13 C5 7 12 1 17 3 C24 5 22 12 16 15 Q13 17 10 13 Z M10 13 L6 17 Q2"
                                    + " 15 2 19 Q2 23 6 21 Q9 24 10 20 L13 16";
                    case "cake" ->
                            "M3 11 H21 V21 H3 Z M3 15 Q6 19 9 15 Q12 19 15 15 Q18 19 21 15 M6 11 V7"
                                    + " H18 V11 M12 7 V4 M12 1 Q9 3 12 4 Q15 3 12 1";
                    case "drink" -> "M5 6 H19 L17 22 H7 Z M10 6 L13 2 H19 M6 10 H18";
                    case "leaf" ->
                            "M21 3 C10 1 2 6 4 15 C7 24 22 20 21 3 Z M3 22 L16 9 M8 16 L8 10 M12 12"
                                    + " L18 12";
                    case "bowl" ->
                            "M2 11 H22 Q21 21 12 21 Q3 21 2 11 Z M8 11 L5 2 M12 11 L12 2 M15 11 L21"
                                    + " 3";
                    case "refresh" ->
                            "M20 8 A9 9 0 0 0 5 5 L2 8 M2 2 V8 H8 M4 16 A9 9 0 0 0 19 19 L22 16 M16"
                                    + " 16 H22 V22";
                    case "trash" ->
                            "M3 6 H21 M8 6 V3 H16 V6 M5 6 L6 22 H18 L19 6 M10 10 V18 M14 10 V18";
                    case "arrow" -> "M4 12 H20 M13 5 L20 12 L13 19";
                    case "check" -> "M4 12 L9 17 L21 5";
                    case "clock" -> "M12 2 A10 10 0 1 0 12.1 2 M12 6 V12 L16 15";
                    case "wallet" ->
                            "M3 6 H21 V21 H3 Z M3 6 V3 H17 V6 M16 11 H22 V16 H16 Z M18 13.5 H18.1";
                    case "truck", "driver" ->
                            "M2 6 H14 V17 H2 Z M14 10 H19 L22 13 V17 H14 Z M6 19 A2 2 0 1 0 6.1 19"
                                    + " M18 19 A2 2 0 1 0 18.1 19";
                    case "plus" -> "M12 5 V19 M5 12 H19";
                    case "edit" -> "M4 20 H8 L19 9 L15 5 L4 16 V20 Z M13 7 L17 11";
                    case "tag" -> "M3 12 V4 H11 L21 14 L13 22 Z M7 8 A1 1 0 1 0 7.1 8";
                    case "shield" ->
                            "M12 2 L20 6 V12 C20 17 16 20 12 22 C8 20 4 17 4 12 V6 Z M9 12 L11 14"
                                    + " L15 10";
                    default ->
                            "M3 3 H9 V9 H3 Z M15 3 H21 V9 H15 Z M3 15 H9 V21 H3 Z M15 15 H21 V21"
                                    + " H15 Z";
                };
        SVGPath svg = new SVGPath();
        svg.setContent(path);
        svg.getStyleClass().add("icon-stroke");
        svg.setStrokeLineCap(StrokeLineCap.ROUND);
        svg.setStrokeLineJoin(StrokeLineJoin.ROUND);
        svg.getTransforms().add(new Scale(size / 24, size / 24));
        getChildren().setAll(new Group(svg));
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
    }
}
