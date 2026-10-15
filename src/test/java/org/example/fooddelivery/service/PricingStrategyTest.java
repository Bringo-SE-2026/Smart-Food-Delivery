package org.example.fooddelivery.service;

import org.example.fooddelivery.service.strategy.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class PricingStrategyTest {
    @Test
    void testNormalPricing() {
        PricingStrategy strategy = new NormalPricingStrategy();
        assertEquals(26.0, strategy.calculateFinalPrice(20.0, 4.0), 0.001);
    }

    @Test
    void testExpressPricing() {
        PricingStrategy strategy = new ExpressPricingStrategy();
        assertEquals(31.0, strategy.calculateFinalPrice(20.0, 4.0), 0.001);
    }

    @Test
    void testPeakHourPricing() {
        PricingStrategy strategy = new PeakHourPricingStrategy();
        assertEquals(30.0, strategy.calculateFinalPrice(20.0, 4.0), 0.001);
    }

    @Test
    void testPromotionalPricing() {
        PricingStrategy strategy = new PromotionalPricingStrategy();
        assertEquals(23.0, strategy.calculateFinalPrice(20.0, 4.0), 0.001);
    }

    @Test
    void testNegativeValuesThrowException() {
        PricingStrategy normal = new NormalPricingStrategy();
        assertThrows(IllegalArgumentException.class, () -> normal.calculateFinalPrice(-10.0, 5.0));
        assertThrows(IllegalArgumentException.class, () -> normal.calculateFinalPrice(10.0, -5.0));

        PricingStrategy express = new ExpressPricingStrategy();
        assertThrows(IllegalArgumentException.class, () -> express.calculateFinalPrice(-5.0, 2.0));

        PricingStrategy peak = new PeakHourPricingStrategy();
        assertThrows(IllegalArgumentException.class, () -> peak.calculateFinalPrice(-5.0, 2.0));

        PricingStrategy promo = new PromotionalPricingStrategy();
        assertThrows(IllegalArgumentException.class, () -> promo.calculateFinalPrice(-5.0, 2.0));
    }
}
