package org.example.fooddelivery.domain;

import org.example.fooddelivery.service.strategy.ExpressPricingStrategy;
import org.example.fooddelivery.service.strategy.NormalPricingStrategy;
import org.example.fooddelivery.service.strategy.PeakHourPricingStrategy;
import org.example.fooddelivery.service.strategy.PromotionalPricingStrategy;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OrderReceiptBreakdownTest {
    @Test
    void testStandardReceiptHasDeliveryChargeWithoutAdjustment() {
        Order order = new StandardOrder(1, null, null, List.of(), 20, 2, "Nablus");
        order.setFinalPrice(new NormalPricingStrategy().calculateFinalPrice(20, 2));

        assertEquals(3, order.getDeliveryCharge(), 0.001);
        assertEquals(0, order.getPriceAdjustment(), 0.001);
        assertEquals(23, order.getFinalPrice(), 0.001);
    }

    @Test
    void testPromotionalDiscountDoesNotReduceDisplayedDeliveryCharge() {
        Order order = new StandardOrder(1, null, null, List.of(), 20, 2, "Nablus");
        order.setFinalPrice(new PromotionalPricingStrategy().calculateFinalPrice(20, 2));

        assertEquals(3, order.getDeliveryCharge(), 0.001);
        assertEquals(-3, order.getPriceAdjustment(), 0.001);
        assertEquals(20, order.getFinalPrice(), 0.001);
    }

    @Test
    void testScheduledReceiptSeparatesPeakAdjustmentFromDeliveryCharge() {
        Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        Order order = new ScheduledOrder(1, null, null, List.of(), 20, 2, "Nablus",
                LocalDateTime.of(2026, 1, 2, 12, 0), clock);
        order.setFinalPrice(new PeakHourPricingStrategy().calculateFinalPrice(20, 2));

        assertEquals(3, order.getDeliveryCharge(), 0.001);
        assertEquals(4, order.getPriceAdjustment(), 0.001);
        assertEquals(27, order.getFinalPrice(), 0.001);
    }

    @Test
    void testExpressReceiptIncludesSingleExpressFeeWithoutFalseAdjustment() {
        Order order = new ExpressOrder(1, null, null, List.of(), 20, 2, "Nablus");
        order.setFinalPrice(new ExpressPricingStrategy().calculateFinalPrice(20, 2));

        assertEquals(8, order.getDeliveryCharge(), 0.001);
        assertEquals(0, order.getPriceAdjustment(), 0.001);
        assertEquals(28, order.getFinalPrice(), 0.001);
    }
}
