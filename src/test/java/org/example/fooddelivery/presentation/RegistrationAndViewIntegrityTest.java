package org.example.fooddelivery.presentation;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.*;
import org.example.fooddelivery.service.AuthService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class RegistrationAndViewIntegrityTest {

    @BeforeEach
    void setUp() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @AfterEach
    void tearDown() {
        DatabaseConnection.resetConnectionState();
        DatabaseConnection.clearTemporaryStorage();
    }

    @Test
    void customerRegistrationLoginCaseInsensitiveRolesAndDashboardFXMLIntegrity() throws Exception {
        UserRepository userRepo = new UserRepository();
        AuthService authService = new AuthService(userRepo);

        User nbogh = authService.login("Nbogh", "124124.g");
        assertEquals(Role.Customer, nbogh.getRole());

        User ahmad = authService.login("Ahmad", "123123");
        assertEquals(Role.Customer, ahmad.getRole());

        User raneem = authService.login("Raneem", "1234r");
        assertEquals(Role.Manger, raneem.getRole());

        User newCustomer = new User(
                "maram@example.com", "secret99", Role.Customer,
                "Maram Ali", "0599123456", 32.2211, 35.2544);
        newCustomer.setAddress("Nablus");
        authService.register(newCustomer);

        User loggedInByEmail = authService.login("  maram@example.com  ", "secret99");
        assertNotNull(loggedInByEmail);
        assertEquals(Role.Customer, loggedInByEmail.getRole());
        assertEquals("Maram Ali", loggedInByEmail.getFullName());

        assertThrows(IllegalArgumentException.class,
                () -> authService.login("Maram Ali", "secret99"));

        assertEquals(Role.Customer, Role.fromString("CUSTOMER"));
        assertEquals(Role.Customer, Role.fromString("customer"));
        assertEquals(Role.Customer, Role.fromString(null));
        assertEquals(Role.Manger, Role.fromString("MANAGER"));
        assertEquals(Role.Manger, Role.fromString("Manger"));

        Connection conn = mock(Connection.class);
        PreparedStatement stmt = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);

        when(conn.prepareStatement(anyString())).thenReturn(stmt);
        when(stmt.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true);
        when(rs.getString("username")).thenReturn("existing_db_cust");
        when(rs.getString("password")).thenReturn("pass123");
        when(rs.getString("role")).thenReturn("CUSTOMER");
        when(rs.getString("full_name")).thenReturn("Existing Customer");
        when(rs.getString("phone")).thenReturn("0599000111");
        when(rs.getString("address")).thenReturn("Nablus");
        when(rs.getDouble("latitude")).thenReturn(32.2211);
        when(rs.getDouble("longitude")).thenReturn(35.2544);

        DatabaseConnection.setConnectionSupplier(() -> conn);

        User dbCustomer = authService.login("existing_db_cust", "pass123");
        assertNotNull(dbCustomer);
        assertEquals(Role.Customer, dbCustomer.getRole());

        when(stmt.executeUpdate()).thenReturn(1);
        dbCustomer.setAddress("Rafidia, Nablus");
        userRepo.updateUser(dbCustomer);

        verify(conn, atLeastOnce()).prepareStatement(
                contains("UPDATE users SET full_name = ?, phone = ?, address = ?"));

        DatabaseConnection.resetConnectionState();

        List<String> fxmlFiles = List.of(
                "BringoHome.fxml",
                "Restaurants.fxml",
                "Profile.fxml",
                "Cart.fxml",
                "MyOrders.fxml",
                "OrderSuccess.fxml",
                "RestaurantMenuDialog.fxml",
                "MapDialog.fxml",
                "log.fxml",
                "Sign up soft.fxml",
                "manager_dashboard.fxml",
                "ManagerOrders.fxml",
                "ManagerRestaurants.fxml",
                "ManagerDrivers.fxml",
                "ManagerProfile.fxml"
        );

        for (String file : fxmlFiles) {
            var url = getClass().getResource("/org/example/fooddelivery/" + file);
            assertNotNull(url, "FXML resource must exist: " + file);

            Path fxmlPath = Path.of(
                    "src", "main", "resources", "org", "example", "fooddelivery", file);
            String content = Files.readString(fxmlPath);

            assertTrue(content.contains("<?import javafx.scene.layout."),
                    file + " must import javafx.scene.layout classes so FXMLLoader does not fail");
            assertTrue(content.contains("<?import javafx.scene.control."),
                    file + " must import javafx.scene.control classes so FXMLLoader does not fail");
        }
    }
}