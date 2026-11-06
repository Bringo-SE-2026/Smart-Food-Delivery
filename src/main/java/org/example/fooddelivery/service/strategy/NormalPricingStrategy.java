package org.example.fooddelivery.service.strategy;

public class NormalPricingStrategy implements PricingStrategy {
    private static final double RATE_PER_KM = 1.5;

    @Override
    public double calculateFinalPrice(double baseTotal, double deliveryDistance) {
        if (!Double.isFinite(baseTotal) || !Double.isFinite(deliveryDistance) || baseTotal < 0 || deliveryDistance < 0) {
            throw new IllegalArgumentException("Distance and base total must be non-negative");
        }
        return baseTotal + (deliveryDistance * RATE_PER_KM);
    }
}
