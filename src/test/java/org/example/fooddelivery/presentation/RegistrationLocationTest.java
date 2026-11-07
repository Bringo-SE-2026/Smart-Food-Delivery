package org.example.fooddelivery.presentation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationLocationTest {
    @Test
    void testNewFormHasNoDefaultPin() {
        RegistrationLocation location = new RegistrationLocation();

        assertNull(location.selected());
        assertFalse(location.resolve(null, "Unselected address"));
        assertNull(location.selected());
    }

    @Test
    void testCurrentGeocodingResultKeepsExactCoordinates() {
        RegistrationLocation location = new RegistrationLocation();
        RegistrationLocation.Pin pin = location.select(32.221123, 35.254456);

        assertTrue(location.resolve(pin, "Selected street"));

        assertEquals(new RegistrationLocation.Pin(32.221123, 35.254456, "Selected street"),
                location.selected());
        assertEquals("Location (32.221, 35.254)", pin.address());
    }

    @Test
    void testOlderGeocodingResultCannotReplaceNewSelection() {
        RegistrationLocation location = new RegistrationLocation();
        RegistrationLocation.Pin first = location.select(32.22, 35.25);
        RegistrationLocation.Pin second = location.select(32.23, 35.26);

        assertFalse(location.resolve(first, "Old street"));

        assertSame(second, location.selected());
    }

    @Test
    void testReselectingSameCoordinatesInvalidatesPreviousLookup() {
        RegistrationLocation location = new RegistrationLocation();
        RegistrationLocation.Pin first = location.select(0, -2);
        RegistrationLocation.Pin second = location.select(0, -2);

        assertFalse(location.resolve(first, "Stale address"));

        assertSame(second, location.selected());
        assertEquals("Location (0.000, -2.000)", second.address());
    }

    @Test
    void testUnavailableAddressKeepsSelectedCoordinateLabel() {
        RegistrationLocation location = new RegistrationLocation();
        RegistrationLocation.Pin pin = location.select(0, 0);

        assertFalse(location.resolve(pin, null));
        assertFalse(location.resolve(pin, "  "));

        assertSame(pin, location.selected());
    }
}
