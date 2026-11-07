package org.example.fooddelivery.service;

import org.example.fooddelivery.domain.*;
import org.example.fooddelivery.persistence.DriverRepository;
import org.example.fooddelivery.service.observer.*;
import org.example.fooddelivery.service.strategy.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DriverSelectionBoundaryTest {
    private Order order() {
        return new Order(100, null, null, List.of(), 20, 3, "Nablus");
    }

    @Test void testStrategiesIgnoreNullListsEntriesAndUnavailableDrivers() {
        Driver available = new Driver(1, "Available", 0, 0), busy = new Driver(2, "Busy", 0, 0);
        busy.setAvailable(false);
        for (DriverSelectionStrategy strategy : List.of(new NearestDriverStrategy(), new FastestDriverStrategy())) {
            assertNull(strategy.selectDriver(null));
            assertSame(available, strategy.selectDriver(Arrays.asList(null, busy, available)));
        }
    }

    @Test void testBaseDriverRejectsNonfiniteRecordedDeliveryDistance() {
        Driver driver = new Driver(1, "Driver", 0, 0);
        assertFalse(driver.canDeliver(new Order(1, null, null, List.of(), 20, Double.NaN, "Nablus")));
    }

    @Test void testMissingOrderAndMissingStrategyFailBeforeRepositoryRead() {
        DriverRepository drivers = mock(DriverRepository.class);
        DeliveryService service = new DeliveryService(drivers, null);
        assertThrows(IllegalArgumentException.class, () -> service.selectEligibleDriver(null, null));
        assertThrows(IllegalStateException.class, () -> service.selectEligibleDriver(order(), null));
        verifyNoInteractions(drivers);
    }

    @Test void testExplicitStrategyBecomesDefaultForLaterSelection() {
        DriverRepository drivers = mock(DriverRepository.class);
        Driver near = new Driver(1, "Near", 1, 9), fast = new Driver(2, "Fast", 9, 1);
        when(drivers.getAllDrivers()).thenReturn(Arrays.asList(null, near, fast));
        DeliveryService service = new DeliveryService(drivers, new NearestDriverStrategy());
        assertSame(fast, service.selectEligibleDriver(order(), new FastestDriverStrategy()));
        assertSame(fast, service.selectEligibleDriver(order(), null));
    }

    @Test void testReservationUpdatesDetachedSelectionAndCanonicalDriver() {
        DriverRepository drivers = mock(DriverRepository.class);
        Driver detached = new Driver(1, "Driver", 1, 1), canonical = new Driver(1, "Driver", 1, 1);
        when(drivers.getAllDrivers()).thenReturn(List.of(detached));
        when(drivers.findById(1)).thenReturn(canonical);
        Order order = order();
        DeliveryService service = new DeliveryService(drivers, new NearestDriverStrategy());
        assertSame(detached, service.reserveDriver(order, null));
        assertFalse(detached.isAvailable());
        assertFalse(canonical.isAvailable());
        assertSame(detached, order.getDriver());
    }

    @Test void testPersistedAssignmentSkipsDurableObserverButNotOrdinaryObserver() {
        DeliveryService service = new DeliveryService(mock(DriverRepository.class), null);
        DurableOrderObserver durable = mock(DurableOrderObserver.class);
        OrderObserver ordinary = mock(OrderObserver.class);
        service.addObserver(null);
        service.addObserver(durable);
        service.addObserver(ordinary);
        Order order = order();
        service.notifyDriverAssigned(order);
        verifyNoInteractions(durable);
        verify(ordinary).update(order);
    }
}