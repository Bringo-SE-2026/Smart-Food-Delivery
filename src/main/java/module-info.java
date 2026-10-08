
module org.example.fooddelivery {
    opens org.example.fooddelivery.service to org.junit.platform.commons;
    requires javafx.controls;
    requires javafx.fxml;
    requires javafx.web;
    requires jdk.jsobject;

    opens org.example.fooddelivery to javafx.fxml;
    exports org.example.fooddelivery;

    exports org.example.fooddelivery.presentation;
    opens org.example.fooddelivery.presentation to javafx.fxml, javafx.web;

    exports org.example.fooddelivery.domain;
    exports org.example.fooddelivery.service;
    exports org.example.fooddelivery.persistence;
}