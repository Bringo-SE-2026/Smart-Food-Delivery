package org.example.fooddelivery.service.strategy;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class PricingInputBoundaryTest {
    private List<PricingStrategy> strategies() {
        return List.of(new NormalPricingStrategy(), new ExpressPricingStrategy(),
                new PeakHourPricingStrategy(), new PromotionalPricingStrategy());
    }
    @Test void testEveryStrategyRejectsNonfiniteSubtotal() {
        for (PricingStrategy strategy : strategies()) {
            for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                assertThrows(IllegalArgumentException.class, () -> strategy.calculateFinalPrice(bad, 3));
            }
        }
    }
    @Test void testEveryStrategyRejectsNonfiniteDistance() {
        for (PricingStrategy strategy : strategies()) {
            for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                assertThrows(IllegalArgumentException.class, () -> strategy.calculateFinalPrice(20, bad));
            }
        }
    }
    @Test void testEveryStrategyRejectsNegativeDistanceIndependentlyOfSubtotal() {
        for (PricingStrategy strategy : strategies()) {
            assertThrows(IllegalArgumentException.class, () -> strategy.calculateFinalPrice(20, -1));
        }
    }
}